package com.banana.hypermodes.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.data.ImportedIntentStore
import com.banana.hypermodes.data.LocationTransition
import com.banana.hypermodes.data.ModeTrigger
import com.banana.hypermodes.data.ModeTriggerGroup
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Display a trigger group with visual indication for compound (AND) logic
 * Compound triggers can be edited by tapping the card.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TriggerGroupCard(
    group: ModeTriggerGroup,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: (() -> Unit)? = null
) {
    val editLabel = stringResource(R.string.edit_compound_trigger)
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .then(
                if (onEdit != null) {
                    Modifier.combinedClickable(
                        onClick = onEdit,
                        onClickLabel = editLabel,
                        onLongClick = onEdit,
                        onLongClickLabel = editLabel,
                        role = Role.Button
                    )
                } else {
                    Modifier
                }
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (group) {
                    is ModeTriggerGroup.Single -> {
                        // Single line display: icon + title + description
                        Text(
                            text = stringResource(
                                R.string.trigger_summary,
                                triggerTitle(group.trigger),
                                triggerDescription(group.trigger)
                            ),
                            style = MiuixTheme.textStyles.body1,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    is ModeTriggerGroup.Compound -> {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = group.name ?: stringResource(R.string.trigger_group_and_logic),
                                style = MiuixTheme.textStyles.body1
                            )
                            group.triggers.forEach { trigger ->
                                Text(
                                    text = stringResource(
                                        R.string.trigger_summary,
                                        triggerTitle(trigger),
                                        triggerDescription(trigger)
                                    ),
                                    style = MiuixTheme.textStyles.body2
                                )
                            }
                        }
                    }
                }
                
                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Close1.toImageVector(),
                        contentDescription = stringResource(R.string.remove_trigger),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions
                    )
                }
            }
        }
    }
}

@Composable
private fun triggerTitle(trigger: ModeTrigger): String {
    return when (trigger) {
        is ModeTrigger.Time -> stringResource(R.string.trigger_time)
        is ModeTrigger.App -> stringResource(R.string.trigger_app)
        is ModeTrigger.Wifi -> stringResource(R.string.trigger_wifi)
        is ModeTrigger.Bluetooth -> stringResource(R.string.trigger_bluetooth)
        is ModeTrigger.Music -> stringResource(R.string.trigger_music)
        is ModeTrigger.Location -> stringResource(R.string.trigger_location)
        is ModeTrigger.Intent -> stringResource(R.string.trigger_intent)
        is ModeTrigger.Battery -> stringResource(R.string.trigger_battery)
        is ModeTrigger.Nfc -> stringResource(R.string.trigger_nfc)
        is ModeTrigger.Holiday -> stringResource(R.string.trigger_holiday)
    }
}

@Composable
internal fun triggerDescription(trigger: ModeTrigger): String {
    val context = LocalContext.current
    val importedConfigs = remember { ImportedIntentStore.loadAll(context) }
    val separator = stringResource(R.string.list_separator)
    return when (trigger) {
        is ModeTrigger.Time -> {
            val start = "%d:%02d".format(trigger.schedule.startHour, trigger.schedule.startMinute)
            val end = "%d:%02d".format(trigger.schedule.endHour, trigger.schedule.endMinute)
            stringResource(R.string.trigger_time_range, start, end)
        }
        is ModeTrigger.App -> {
            val pm = context.packageManager
            trigger.packageNames.joinToString(separator) { packageName ->
                try {
                    val appInfo = pm.getApplicationInfo(packageName, 0)
                    pm.getApplicationLabel(appInfo).toString()
                } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                    packageName
                }
            }
        }
        is ModeTrigger.Wifi -> trigger.ssids.joinToString(separator)
        is ModeTrigger.Bluetooth -> {
            if (trigger.matchAnyCarAudio) stringResource(R.string.any_car_bluetooth)
            else {
                val bluetoothAdapter = context.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter
                trigger.deviceAddresses.joinToString(separator) { address ->
                    try {
                        bluetoothAdapter?.getRemoteDevice(address)?.name ?: address
                    } catch (_: SecurityException) {
                        address
                    } catch (_: IllegalArgumentException) {
                        address
                    }
                }
            }
        }
        is ModeTrigger.Music -> stringResource(R.string.trigger_on_music)
        is ModeTrigger.Location -> stringResource(
            if (trigger.transition == LocationTransition.ARRIVE) R.string.trigger_on_location_arrive
            else R.string.trigger_on_location_leave,
            trigger.target.addressName ?: stringResource(R.string.location_trigger)
        )
        is ModeTrigger.Intent -> {
            importedConfigs.firstNotNullOfOrNull { config ->
                if (config.packageName == trigger.packageName) {
                    config.intents.firstOrNull { action ->
                        action.intents.any { it == trigger.activateAction || it == trigger.deactivateAction }
                    }?.name
                } else null
            } ?: (trigger.activateAction ?: stringResource(R.string.intent_trigger))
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
