package com.banana.hypermodes.ui

import com.banana.hypermodes.ui.components.GlassBackButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import com.banana.hypermodes.ui.components.LocalPageBackdrop
import com.banana.hypermodes.ui.components.GlassPageScaffold
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.data.Mode
import com.banana.hypermodes.ui.components.DropdownSettingItem
import com.banana.hypermodes.utils.RefreshRateManager
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun DisplayOptionsScreen(
    mode: Mode,
    onBack: () -> Unit,
    onSave: (Mode) -> Unit
) {
    val context = LocalContext.current
    var editedMode by remember { mutableStateOf(mode) }
    BackHandler(onBack = onBack)

    val scrollBehavior = MiuixScrollBehavior()

    val supportedRates = remember {
        RefreshRateManager.getCachedRefreshRates(context).ifEmpty { listOf(60, 90, 120, 144) }
    }

    val isAdaptiveRefreshRateProSupported = remember {
        runCatching {
            val systemPropertiesClass = Class.forName("android.os.SystemProperties")
            val getBooleanMethod = systemPropertiesClass.getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
            getBooleanMethod.invoke(null, "ro.display.enable_pwm_switch", false) as Boolean
        }.getOrDefault(defaultValue = true)
    }

    val isRefreshRateSupported = remember {
        runCatching {
            val systemPropertiesClass = Class.forName("android.os.SystemProperties")
            val getBooleanMethod = systemPropertiesClass.getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
            getBooleanMethod.invoke(null, "ro.display.enable_pwm_switch", false) as Boolean
        }.getOrDefault(defaultValue = false)
    }

    val isEyeCareSupported = remember {
        runCatching {
            val featureParserClass = Class.forName("miui.util.FeatureParser")
            val getBooleanMethod = featureParserClass.getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
            getBooleanMethod.invoke(null, "support_qingshan_eyecare", false) as Boolean
        }.getOrDefault(defaultValue = false)
    }

    val isAodSupported = remember {
        runCatching {
            val systemPropertiesClass = Class.forName("android.os.SystemProperties")
            val getMethod = systemPropertiesClass.getMethod("get", String::class.java)
            val aodMask = getMethod.invoke(null, "ro.miui.special.aod.mask") as String
            val miuiVersion = getMethod.invoke(null, "ro.miui.ui.version.name") as String
            aodMask.isNotEmpty() || miuiVersion.isNotEmpty()
        }.getOrDefault(defaultValue = true)
    }

    val isGestureWakeupSupported = remember {
        runCatching {
            val featureParserClass = Class.forName("miui.util.FeatureParser")
            val getBooleanMethod = featureParserClass.getMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
            getBooleanMethod.invoke(null, "support_gesture_wakeup", false) as Boolean
        }.getOrDefault(defaultValue = true)
    }

    val booleanOptions = listOf(
        true to stringResource(R.string.option_on),
        false to stringResource(R.string.option_off)
    )

    val themeOptions = listOf(
        0 to stringResource(R.string.theme_light),
        1 to stringResource(R.string.theme_dark)
    )

    GlassPageScaffold(
        topBar = {
            GlassTopAppBar(
                backdrop = LocalPageBackdrop.current,
                progressiveBlur = true,
                title = stringResource(R.string.display_options),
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

            // Theme Override
            item {
                DropdownSettingItem(
                    title = stringResource(R.string.theme_option),
                    subtitle = stringResource(R.string.theme_option_desc),
                    selected = editedMode.settings.darkMode != null,
                    onToggle = { enabled ->
                        editedMode = editedMode.copy(
                            settings = editedMode.settings.copy(darkMode = if (enabled) 1 else null)
                        )
                        onSave(editedMode)
                    },
                    value = editedMode.settings.darkMode ?: 1,
                    options = themeOptions,
                    onValueChange = { value ->
                        editedMode = editedMode.copy(
                            settings = editedMode.settings.copy(darkMode = value)
                        )
                        onSave(editedMode)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            // Always-on Display
            if (isAodSupported) {
                item {
                    DropdownSettingItem(
                        title = stringResource(R.string.aod_option),
                        subtitle = stringResource(R.string.aod_option_desc),
                        selected = editedMode.settings.enableAod != null,
                        onToggle = { enabled ->
                            editedMode = editedMode.copy(
                                settings = editedMode.settings.copy(enableAod = if (enabled) true else null)
                            )
                            onSave(editedMode)
                        },
                        value = editedMode.settings.enableAod ?: true,
                        options = booleanOptions,
                        onValueChange = { value ->
                            editedMode = editedMode.copy(
                                settings = editedMode.settings.copy(enableAod = value)
                            )
                            onSave(editedMode)
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // Grayscale
            item {
                DropdownSettingItem(
                    title = stringResource(R.string.grayscale_mode),
                    subtitle = stringResource(R.string.grayscale_mode_desc),
                    selected = editedMode.settings.enableGrayscale != null,
                    onToggle = { enabled ->
                        editedMode = editedMode.copy(
                            settings = editedMode.settings.copy(enableGrayscale = if (enabled) true else null)
                        )
                        onSave(editedMode)
                    },
                    value = editedMode.settings.enableGrayscale ?: true,
                    options = booleanOptions,
                    onValueChange = { value ->
                        editedMode = editedMode.copy(
                            settings = editedMode.settings.copy(enableGrayscale = value)
                        )
                        onSave(editedMode)
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            // Refresh rate
            if (isRefreshRateSupported) {
                item {
                    DropdownSettingItem(
                        title = stringResource(R.string.refresh_rate_option),
                        subtitle = stringResource(R.string.refresh_rate_option_desc),
                        selected = editedMode.settings.enableRefreshRate == true,
                        onToggle = { enabled ->
                            editedMode = editedMode.copy(
                                settings = editedMode.settings.copy(enableRefreshRate = if (enabled) true else null)
                            )
                            onSave(editedMode)
                        },
                        value = editedMode.settings.refreshRate,
                        options = (supportedRates + editedMode.settings.refreshRate).distinct().sorted().map { rate ->
                            rate to stringResource(R.string.refresh_rate_unit, rate)
                        },
                        onValueChange = { rate ->
                            editedMode = editedMode.copy(
                                settings = editedMode.settings.copy(refreshRate = rate)
                            )
                            onSave(editedMode)
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // Eye Care
            if (isEyeCareSupported) {
                item {
                    DropdownSettingItem(
                        title = stringResource(R.string.eye_care_mode),
                        subtitle = stringResource(R.string.eye_care_mode_desc),
                        selected = editedMode.settings.enableEyeCare != null,
                        onToggle = { enabled ->
                            editedMode = editedMode.copy(
                                settings = editedMode.settings.copy(enableEyeCare = if (enabled) true else null)
                            )
                            onSave(editedMode)
                        },
                        value = editedMode.settings.enableEyeCare ?: true,
                        options = booleanOptions,
                        onValueChange = { value ->
                            editedMode = editedMode.copy(
                                settings = editedMode.settings.copy(enableEyeCare = value)
                            )
                            onSave(editedMode)
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // Adaptive Refresh Rate Pro
            if (isAdaptiveRefreshRateProSupported) {
                item {
                    DropdownSettingItem(
                        title = stringResource(R.string.adaptive_refresh_rate_pro),
                        subtitle = stringResource(R.string.adaptive_refresh_rate_pro_desc),
                        selected = editedMode.settings.enableAdaptiveRefreshRatePro != null,
                        onToggle = { enabled ->
                            editedMode = editedMode.copy(
                                settings = editedMode.settings.copy(enableAdaptiveRefreshRatePro = if (enabled) true else null)
                            )
                            onSave(editedMode)
                        },
                        value = editedMode.settings.enableAdaptiveRefreshRatePro ?: true,
                        options = booleanOptions,
                        onValueChange = { value ->
                            editedMode = editedMode.copy(
                                settings = editedMode.settings.copy(enableAdaptiveRefreshRatePro = value)
                            )
                            onSave(editedMode)
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // Raise to Wake
            if (isGestureWakeupSupported) {
                item {
                    DropdownSettingItem(
                        title = stringResource(R.string.raise_to_wake),
                        subtitle = stringResource(R.string.raise_to_wake_desc),
                        selected = editedMode.settings.enableRaiseToWake != null,
                        onToggle = { enabled ->
                            editedMode = editedMode.copy(
                                settings = editedMode.settings.copy(enableRaiseToWake = if (enabled) true else null)
                            )
                            onSave(editedMode)
                        },
                        value = editedMode.settings.enableRaiseToWake ?: true,
                        options = booleanOptions,
                        onValueChange = { value ->
                            editedMode = editedMode.copy(
                                settings = editedMode.settings.copy(enableRaiseToWake = value)
                            )
                            onSave(editedMode)
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // Wake for Notifications
            item {
                DropdownSettingItem(
                    title = stringResource(R.string.wake_for_notifications),
                    subtitle = stringResource(R.string.wake_for_notifications_desc),
                    selected = editedMode.settings.enableWakeForNotifications != null,
                    onToggle = { enabled ->
                        editedMode = editedMode.copy(
                            settings = editedMode.settings.copy(enableWakeForNotifications = if (enabled) true else null)
                        )
                        onSave(editedMode)
                    },
                    value = editedMode.settings.enableWakeForNotifications ?: true,
                    options = booleanOptions,
                    onValueChange = { value ->
                        editedMode = editedMode.copy(
                            settings = editedMode.settings.copy(enableWakeForNotifications = value)
                        )
                        onSave(editedMode)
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
