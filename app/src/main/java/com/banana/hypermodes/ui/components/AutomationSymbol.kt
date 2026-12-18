package com.banana.hypermodes.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.banana.hypermodes.R
import com.banana.hypermodes.automation.BlockType
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Alarm
import top.yukonga.miuix.kmp.icon.symbol.Annotation
import top.yukonga.miuix.kmp.icon.symbol.Battery
import top.yukonga.miuix.kmp.icon.symbol.BatteryNew100Charging
import top.yukonga.miuix.kmp.icon.symbol.BatteryPowerSavingMode
import top.yukonga.miuix.kmp.icon.symbol.BeastMode
import top.yukonga.miuix.kmp.icon.symbol.Blocklist
import top.yukonga.miuix.kmp.icon.symbol.Bluetooth
import top.yukonga.miuix.kmp.icon.symbol.Car
import top.yukonga.miuix.kmp.icon.symbol.Carrier
import top.yukonga.miuix.kmp.icon.symbol.Compass
import top.yukonga.miuix.kmp.icon.symbol.ConnectionSpeed
import top.yukonga.miuix.kmp.icon.symbol.ControlCenter
import top.yukonga.miuix.kmp.icon.symbol.CoolFeatures
import top.yukonga.miuix.kmp.icon.symbol.CoverDisplay
import top.yukonga.miuix.kmp.icon.symbol.Cycle
import top.yukonga.miuix.kmp.icon.symbol.Date
import top.yukonga.miuix.kmp.icon.symbol.DisplayBrightness
import top.yukonga.miuix.kmp.icon.symbol.ECard
import top.yukonga.miuix.kmp.icon.symbol.EyeProtection
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.icon.symbol.Flashlight
import top.yukonga.miuix.kmp.icon.symbol.Gift
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Help
import top.yukonga.miuix.kmp.icon.symbol.Hotspot
import top.yukonga.miuix.kmp.icon.symbol.Location
import top.yukonga.miuix.kmp.icon.symbol.LockScreen
import top.yukonga.miuix.kmp.icon.symbol.Merge
import top.yukonga.miuix.kmp.icon.symbol.MindMap
import top.yukonga.miuix.kmp.icon.symbol.MobileNetwork
import top.yukonga.miuix.kmp.icon.symbol.MoreConnections
import top.yukonga.miuix.kmp.icon.symbol.Music1
import top.yukonga.miuix.kmp.icon.symbol.NewMessage
import top.yukonga.miuix.kmp.icon.symbol.NotificationReminders
import top.yukonga.miuix.kmp.icon.symbol.Notifications
import top.yukonga.miuix.kmp.icon.symbol.OpenWithOtherApp
import top.yukonga.miuix.kmp.icon.symbol.Phone
import top.yukonga.miuix.kmp.icon.symbol.PhoneIcon
import top.yukonga.miuix.kmp.icon.symbol.Power
import top.yukonga.miuix.kmp.icon.symbol.QuietMode
import top.yukonga.miuix.kmp.icon.symbol.Recent
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.RotateLeft
import top.yukonga.miuix.kmp.icon.symbol.Scan
import top.yukonga.miuix.kmp.icon.symbol.Send
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.SignalStrength
import top.yukonga.miuix.kmp.icon.symbol.SimilarFilter
import top.yukonga.miuix.kmp.icon.symbol.Sleep
import top.yukonga.miuix.kmp.icon.symbol.SunProtectionAdvised
import top.yukonga.miuix.kmp.icon.symbol.Talkback
import top.yukonga.miuix.kmp.icon.symbol.Tasks
import top.yukonga.miuix.kmp.icon.symbol.Timer
import top.yukonga.miuix.kmp.icon.symbol.ToggleControlShortcut
import top.yukonga.miuix.kmp.icon.symbol.Unlock
import top.yukonga.miuix.kmp.icon.symbol.VolumeOff
import top.yukonga.miuix.kmp.icon.symbol.VolumeUp
import top.yukonga.miuix.kmp.icon.symbol.Waiting
import top.yukonga.miuix.kmp.icon.symbol.Wifi73Bars
import top.yukonga.miuix.kmp.icon.symbol.WorldClock
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val automationTriggerSymbol = MiuixIcons.Symbol.ToggleControlShortcut

internal data class AutomationSymbolChoice(
    val storedValue: String,
    val symbol: VariableSymbol,
    @StringRes val label: Int
)

private fun String.withoutEmojiPresentation() = replace("\uFE0F", "").replace("\uFE0E", "")

private val sharedModeSymbols = modeSymbols.associateBy { it.storedValue.withoutEmojiPresentation() }

private fun sharedAutomationSymbol(value: String): AutomationSymbolChoice {
    val choice = sharedModeSymbols.getValue(value.withoutEmojiPresentation())
    return AutomationSymbolChoice(choice.storedValue, choice.symbol, choice.label)
}

// SavedAutomation.icon remains the original key for import, export, and downgrade compatibility.
internal val automationSymbolChoices = listOf(
    AutomationSymbolChoice("🤖", MiuixIcons.Symbol.Tasks, R.string.automation_title),
    AutomationSymbolChoice("⚡", MiuixIcons.Symbol.Power, R.string.automation_symbol_power),
    AutomationSymbolChoice("🔄", MiuixIcons.Symbol.Refresh, R.string.automation_symbol_refresh),
    sharedAutomationSymbol("⏰"),
    sharedAutomationSymbol("📍"),
    AutomationSymbolChoice("🎯", MiuixIcons.Symbol.Compass, R.string.automation_symbol_target),
    AutomationSymbolChoice("🔔", MiuixIcons.Symbol.Notifications, R.string.automation_symbol_notifications),
    sharedAutomationSymbol("🌙"),
    AutomationSymbolChoice("☀️", MiuixIcons.Symbol.SunProtectionAdvised, R.string.automation_symbol_sun),
    sharedAutomationSymbol("🏠"),
    sharedAutomationSymbol("🚗"),
    sharedAutomationSymbol("💼"),
    AutomationSymbolChoice("📱", MiuixIcons.Symbol.Phone, R.string.automation_symbol_phone),
    AutomationSymbolChoice("🎵", MiuixIcons.Symbol.Music1, R.string.mode_symbol_music),
    AutomationSymbolChoice("🔊", MiuixIcons.Symbol.VolumeUp, R.string.automation_param_volume),
    sharedAutomationSymbol("💡"),
    AutomationSymbolChoice("📶", MiuixIcons.Symbol.Wifi73Bars, R.string.mode_symbol_wifi),
    AutomationSymbolChoice("🔵", MiuixIcons.Symbol.Bluetooth, R.string.bluetooth_control),
    sharedAutomationSymbol("🔕"),
    AutomationSymbolChoice("🔋", MiuixIcons.Symbol.Battery, R.string.automation_symbol_battery),
    AutomationSymbolChoice("⚙️", MiuixIcons.Symbol.Settings, R.string.automation_symbol_settings),
    sharedAutomationSymbol("🎮"),
    sharedAutomationSymbol("📖"),
    sharedAutomationSymbol("🛠️"),
    AutomationSymbolChoice("🎪", MiuixIcons.Symbol.Gift, R.string.automation_symbol_events),
    sharedAutomationSymbol("🎨"),
    AutomationSymbolChoice("🧪", MiuixIcons.Symbol.CoolFeatures, R.string.automation_symbol_experiments),
    AutomationSymbolChoice("🔬", MiuixIcons.Symbol.Scan, R.string.automation_symbol_research),
    sharedAutomationSymbol("🎬"),
)

private val automationSymbolsByValue =
    automationSymbolChoices.associateBy { it.storedValue.withoutEmojiPresentation() }

internal fun automationSymbolChoice(value: String): AutomationSymbolChoice? =
    automationSymbolsByValue[value.withoutEmojiPresentation()]

@Composable
internal fun AutomationIcon(
    value: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    tint: Color = MiuixTheme.colorScheme.onSurface
) {
    val key = value.withoutEmojiPresentation()
    val symbol = automationSymbolsByValue[key]?.symbol
        ?: sharedModeSymbols[key]?.symbol
        ?: MiuixIcons.Symbol.Tasks
    Icon(
        painter = rememberSymbolPainter(symbol),
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint
    )
}

internal fun automationBlockSymbol(type: BlockType): VariableSymbol = when (type) {
    BlockType.TriggerTime -> MiuixIcons.Symbol.Recent
    BlockType.TriggerWifi,
    BlockType.ToggleWifi,
    BlockType.CheckWifiState -> MiuixIcons.Symbol.Wifi73Bars
    BlockType.TriggerBluetooth,
    BlockType.ToggleBluetooth,
    BlockType.CheckBluetoothState -> MiuixIcons.Symbol.Bluetooth
    BlockType.TriggerBattery, BlockType.CheckBatteryLevel -> MiuixIcons.Symbol.Battery
    BlockType.TriggerCharging, BlockType.CheckChargingState -> MiuixIcons.Symbol.BatteryNew100Charging
    BlockType.TriggerNetwork, BlockType.CheckNetworkType -> MiuixIcons.Symbol.MoreConnections
    BlockType.TriggerMusic, BlockType.CheckMusicPlaying -> MiuixIcons.Symbol.Music1
    BlockType.TriggerApp, BlockType.CheckAppForeground -> MiuixIcons.Symbol.GridView
    BlockType.TriggerDayOfWeek, BlockType.CheckDayOfWeek -> MiuixIcons.Symbol.Date
    BlockType.TriggerIntent -> MiuixIcons.Symbol.NewMessage
    BlockType.TriggerLocation,
    BlockType.ToggleGps,
    BlockType.CheckGpsState -> MiuixIcons.Symbol.Location
    BlockType.TriggerAlarm -> MiuixIcons.Symbol.Alarm
    BlockType.TriggerScreen, BlockType.CheckScreenState -> MiuixIcons.Symbol.LockScreen
    BlockType.TriggerSun, BlockType.SetAutoBrightness -> MiuixIcons.Symbol.SunProtectionAdvised
    BlockType.TriggerHoliday -> MiuixIcons.Symbol.Gift
    BlockType.TriggerNfc,
    BlockType.ToggleNfc,
    BlockType.CheckNfcState -> MiuixIcons.Symbol.ECard
    BlockType.ToggleMobileData, BlockType.CheckMobileDataState -> MiuixIcons.Symbol.MobileNetwork
    BlockType.ToggleAirplane, BlockType.CheckAirplaneState -> MiuixIcons.Symbol.WorldClock
    BlockType.ToggleHotspot, BlockType.CheckHotspotState -> MiuixIcons.Symbol.Hotspot
    BlockType.ToggleFlashlight -> MiuixIcons.Symbol.Flashlight
    BlockType.ToggleAutoRotate, BlockType.CheckAutoRotateState -> MiuixIcons.Symbol.RotateLeft
    BlockType.ToggleBatterySaver -> MiuixIcons.Symbol.BatteryPowerSavingMode
    BlockType.SetSilentMode, BlockType.CheckSilentState -> MiuixIcons.Symbol.VolumeOff
    BlockType.SetDnd, BlockType.CheckDndState -> MiuixIcons.Symbol.QuietMode
    BlockType.AdjustVolume, BlockType.CheckVolumeLevel -> MiuixIcons.Symbol.VolumeUp
    BlockType.AdjustBrightness, BlockType.CheckBrightnessLevel -> MiuixIcons.Symbol.DisplayBrightness
    BlockType.SetDarkMode -> MiuixIcons.Symbol.Sleep
    BlockType.SetGrayscale -> MiuixIcons.Symbol.SimilarFilter
    BlockType.SetRaiseToWake -> MiuixIcons.Symbol.PhoneIcon
    BlockType.SetWakeForNotifications -> MiuixIcons.Symbol.NotificationReminders
    BlockType.SetEyeCare -> MiuixIcons.Symbol.EyeProtection
    BlockType.SetRefreshRate -> MiuixIcons.Symbol.Refresh
    BlockType.SetAdaptiveRefreshRatePro -> MiuixIcons.Symbol.ConnectionSpeed
    BlockType.SetAod -> MiuixIcons.Symbol.CoverDisplay
    BlockType.SetPerformanceMode -> MiuixIcons.Symbol.BeastMode
    BlockType.Set5g -> MiuixIcons.Symbol.SignalStrength
    BlockType.SetPreferredSim -> MiuixIcons.Symbol.Carrier
    BlockType.SetMotionSicknessRelief -> MiuixIcons.Symbol.Car
    BlockType.SetMode -> MiuixIcons.Symbol.ControlCenter
    BlockType.OpenApp -> MiuixIcons.Symbol.OpenWithOtherApp
    BlockType.SuspendApps -> MiuixIcons.Symbol.Blocklist
    BlockType.UnsuspendApps -> MiuixIcons.Symbol.Unlock
    BlockType.SendIntent -> MiuixIcons.Symbol.Send
    BlockType.Speak -> MiuixIcons.Symbol.Talkback
    BlockType.ThirdPartyAction -> MiuixIcons.Symbol.OpenWithOtherApp
    BlockType.IfCondition -> MiuixIcons.Symbol.MindMap
    BlockType.RepeatCount -> MiuixIcons.Symbol.Cycle
    BlockType.Wait -> MiuixIcons.Symbol.Waiting
    BlockType.Comment -> MiuixIcons.Symbol.Annotation
    BlockType.AndCondition -> MiuixIcons.Symbol.Merge
    BlockType.OrCondition -> MiuixIcons.Symbol.Filter
    BlockType.CheckTimeRange -> MiuixIcons.Symbol.Timer
    is BlockType.Unsupported -> MiuixIcons.Symbol.Help
}

@Composable
internal fun AutomationBlockIcon(
    type: BlockType,
    backgroundTint: Color,
    modifier: Modifier = Modifier,
    iconSize: Dp = 15.dp
) {
    Box(
        modifier = modifier.background(backgroundTint.copy(alpha = 0.15f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = rememberSymbolPainter(automationBlockSymbol(type)),
            contentDescription = null,
            modifier = Modifier.size(iconSize),
            tint = MiuixTheme.colorScheme.onSurface
        )
    }
}
