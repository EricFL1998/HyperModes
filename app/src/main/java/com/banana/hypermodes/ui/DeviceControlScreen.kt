package com.banana.hypermodes.ui

import com.banana.hypermodes.ui.components.GlassBackButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import com.banana.hypermodes.ui.components.GlassPageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.data.Mode
import com.banana.hypermodes.ui.components.DropdownSettingItem
import android.telephony.SubscriptionManager
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun DeviceControlScreen(
    mode: Mode,
    onBack: () -> Unit,
    onSave: (Mode) -> Boolean
) {
    val context = LocalContext.current
    val airplaneModeConflict = stringResource(R.string.airplane_mode_conflict)
    var editedMode by remember { mutableStateOf(mode) }
    var validationError by remember { mutableStateOf<String?>(null) }
    // Active SIM slots, e.g. [0] or [0,1]. Null = query pending.
    var simSlots by remember { mutableStateOf<List<Int>?>(null) }
    BackHandler(onBack = onBack)

    // Enumerate inserted SIMs like the Settings app does:
    // SubscriptionManager.getActiveSubscriptionInfoList() -> simSlotIndex.
    // READ_PHONE_STATE / READ_PRECISE_PHONE_STATE are auto-granted via
    // UniversalPermissionHook so this works without a runtime prompt.
    LaunchedEffect(Unit) {
        simSlots = try {
            val sm = context.getSystemService(SubscriptionManager::class.java)
            sm?.activeSubscriptionInfoList
                ?.mapNotNull { it.simSlotIndex.takeIf { index -> index >= 0 } }
                ?.distinct()
                ?.sorted()
                .orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: UnsupportedOperationException) {
            emptyList()
        }
    }

    val scrollBehavior = MiuixScrollBehavior()

    val is5gSupported = remember {
        runCatching {
            val systemPropertiesClass = Class.forName("android.os.SystemProperties")
            val getMethod = systemPropertiesClass.getMethod("get", String::class.java)
            val support5g = getMethod.invoke(null, "ro.miui.support_5g_choice") as String
            support5g.isNotEmpty()
        }.getOrDefault(defaultValue = true)
    }

    val booleanOptions = listOf(
        true to stringResource(R.string.option_on),
        false to stringResource(R.string.option_off)
    )

    val performanceModes = listOf(
        0 to stringResource(R.string.performance_balanced),
        1 to stringResource(R.string.performance_high),
        2 to stringResource(R.string.performance_power_save)
    )

    // Data SIM options: only offer slots that actually have a SIM inserted.
    val simOptions = buildList {
        simSlots?.forEach { slot ->
            val label = when (slot) {
                0 -> stringResource(R.string.sim_slot_1)
                1 -> stringResource(R.string.sim_slot_2)
                else -> stringResource(R.string.sim_slot_n, slot + 1)
            }
            add(slot to label)
        }
    }

    // Validation function
    fun validateAndSave(newMode: Mode) {
        val settings = newMode.settings

        // Check airplane mode conflicts
        if (settings.airplaneMode == true) {
            if (settings.enableWifi == true || settings.enableBluetooth == true || settings.enable5g == true) {
                validationError = airplaneModeConflict
                return
            }
        }

        validationError = null
        if (onSave(newMode)) editedMode = newMode
    }

    GlassPageScaffold(
        topBar = {
            GlassTopAppBar(
                backdrop = LocalPageBackdrop.current,
                progressiveBlur = true,
                title = stringResource(R.string.device_control),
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

            // Performance Mode
            item {
                DropdownSettingItem(
                    title = stringResource(R.string.performance_mode),
                    subtitle = stringResource(R.string.performance_mode_desc),
                    selected = editedMode.settings.performanceMode != null,
                    onToggle = { enabled ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(performanceMode = if (enabled) 0 else null)
                        )
                        validateAndSave(newMode)
                    },
                    value = editedMode.settings.performanceMode ?: 0,
                    options = performanceModes,
                    onValueChange = { value ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(performanceMode = value)
                        )
                        validateAndSave(newMode)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            // 5G Network
            if (is5gSupported) {
                item {
                    DropdownSettingItem(
                        title = stringResource(R.string.five_g_network),
                        subtitle = stringResource(R.string.five_g_network_desc),
                        selected = editedMode.settings.enable5g != null,
                        onToggle = { enabled ->
                            val newMode = editedMode.copy(
                                settings = editedMode.settings.copy(enable5g = if (enabled) true else null)
                            )
                            validateAndSave(newMode)
                        },
                        value = editedMode.settings.enable5g ?: true,
                        options = booleanOptions,
                        onValueChange = { value ->
                            val newMode = editedMode.copy(
                                settings = editedMode.settings.copy(enable5g = value)
                            )
                            validateAndSave(newMode)
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // WiFi Control
            item {
                DropdownSettingItem(
                    title = stringResource(R.string.wifi_control),
                    subtitle = stringResource(R.string.wifi_control_desc),
                    selected = editedMode.settings.enableWifi != null,
                    onToggle = { enabled ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(enableWifi = if (enabled) true else null)
                        )
                        validateAndSave(newMode)
                    },
                    value = editedMode.settings.enableWifi ?: true,
                    options = booleanOptions,
                    onValueChange = { value ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(enableWifi = value)
                        )
                        validateAndSave(newMode)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            // Bluetooth Control
            item {
                DropdownSettingItem(
                    title = stringResource(R.string.bluetooth_control),
                    subtitle = stringResource(R.string.bluetooth_control_desc),
                    selected = editedMode.settings.enableBluetooth != null,
                    onToggle = { enabled ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(enableBluetooth = if (enabled) true else null)
                        )
                        validateAndSave(newMode)
                    },
                    value = editedMode.settings.enableBluetooth ?: true,
                    options = booleanOptions,
                    onValueChange = { value ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(enableBluetooth = value)
                        )
                        validateAndSave(newMode)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            // Hotspot Control
            item {
                DropdownSettingItem(
                    title = stringResource(R.string.hotspot_control),
                    subtitle = stringResource(R.string.hotspot_control_desc),
                    selected = editedMode.settings.enableHotspot != null,
                    onToggle = { enabled ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(enableHotspot = if (enabled) true else null)
                        )
                        validateAndSave(newMode)
                    },
                    value = editedMode.settings.enableHotspot ?: true,
                    options = booleanOptions,
                    onValueChange = { value ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(enableHotspot = value)
                        )
                        validateAndSave(newMode)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            // Silent Mode
            item {
                DropdownSettingItem(
                    title = stringResource(R.string.silent_mode),
                    subtitle = stringResource(R.string.silent_mode_desc),
                    selected = editedMode.settings.silentMode != null,
                    onToggle = { enabled ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(silentMode = if (enabled) true else null)
                        )
                        validateAndSave(newMode)
                    },
                    value = editedMode.settings.silentMode ?: true,
                    options = booleanOptions,
                    onValueChange = { value ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(silentMode = value)
                        )
                        validateAndSave(newMode)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            // Airplane Mode
            item {
                DropdownSettingItem(
                    title = stringResource(R.string.airplane_mode),
                    subtitle = stringResource(R.string.airplane_mode_desc),
                    selected = editedMode.settings.airplaneMode != null,
                    onToggle = { enabled ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(airplaneMode = if (enabled) false else null)
                        )
                        validateAndSave(newMode)
                    },
                    value = editedMode.settings.airplaneMode ?: false,
                    options = booleanOptions,
                    onValueChange = { value ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(airplaneMode = value)
                        )
                        validateAndSave(newMode)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            // Preferred Data SIM (switch SIM 1 / SIM 2)
            item {
                DropdownSettingItem(
                    title = stringResource(R.string.preferred_sim),
                    subtitle = when {
                        simSlots == null -> stringResource(R.string.sim_detecting)
                        simSlots.isNullOrEmpty() -> stringResource(R.string.sim_none_detected)
                        else -> stringResource(R.string.preferred_sim_desc)
                    },
                    selected = editedMode.settings.preferredSimSlot != null,
                    onToggle = { enabled ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(
                                preferredSimSlot = if (enabled) simOptions.firstOrNull()?.first ?: 0 else null
                            )
                        )
                        validateAndSave(newMode)
                    },
                    value = editedMode.settings.preferredSimSlot ?: (simOptions.firstOrNull()?.first ?: 0),
                    options = simOptions,
                    onValueChange = { value ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(preferredSimSlot = value)
                        )
                        validateAndSave(newMode)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            // Validation error display
            if (validationError != null) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = validationError ?: "",
                            modifier = Modifier.padding(16.dp),
                            color = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.error
                        )
                    }
                }
            }

            // Motion Sickness Relief
            item {
                DropdownSettingItem(
                    title = stringResource(R.string.motion_sickness_relief),
                    subtitle = stringResource(R.string.motion_sickness_relief_desc),
                    selected = editedMode.settings.enableMotionSicknessRelief != null,
                    onToggle = { enabled ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(enableMotionSicknessRelief = if (enabled) true else null)
                        )
                        validateAndSave(newMode)
                    },
                    value = editedMode.settings.enableMotionSicknessRelief ?: true,
                    options = booleanOptions,
                    onValueChange = { value ->
                        val newMode = editedMode.copy(
                            settings = editedMode.settings.copy(enableMotionSicknessRelief = value)
                        )
                        validateAndSave(newMode)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
