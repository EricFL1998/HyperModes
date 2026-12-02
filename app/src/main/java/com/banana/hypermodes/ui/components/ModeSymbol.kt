package com.banana.hypermodes.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.banana.hypermodes.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Alarm
import top.yukonga.miuix.kmp.icon.symbol.Audio
import top.yukonga.miuix.kmp.icon.symbol.BluetoothHeadphones
import top.yukonga.miuix.kmp.icon.symbol.Book
import top.yukonga.miuix.kmp.icon.symbol.Car
import top.yukonga.miuix.kmp.icon.symbol.Computer
import top.yukonga.miuix.kmp.icon.symbol.Date
import top.yukonga.miuix.kmp.icon.symbol.Document
import top.yukonga.miuix.kmp.icon.symbol.Flashlight
import top.yukonga.miuix.kmp.icon.symbol.GameConsole
import top.yukonga.miuix.kmp.icon.symbol.HealthyPhoneUsage
import top.yukonga.miuix.kmp.icon.symbol.HighlighterPen
import top.yukonga.miuix.kmp.icon.symbol.HomeScreen
import top.yukonga.miuix.kmp.icon.symbol.IndoorSports
import top.yukonga.miuix.kmp.icon.symbol.Location
import top.yukonga.miuix.kmp.icon.symbol.MapAlbum
import top.yukonga.miuix.kmp.icon.symbol.Movie
import top.yukonga.miuix.kmp.icon.symbol.OutdoorSports
import top.yukonga.miuix.kmp.icon.symbol.Pet
import top.yukonga.miuix.kmp.icon.symbol.Profile
import top.yukonga.miuix.kmp.icon.symbol.QuietMode
import top.yukonga.miuix.kmp.icon.symbol.Repair1
import top.yukonga.miuix.kmp.icon.symbol.Sleep
import top.yukonga.miuix.kmp.icon.symbol.Starred
import top.yukonga.miuix.kmp.icon.symbol.Steps
import top.yukonga.miuix.kmp.icon.symbol.Store
import top.yukonga.miuix.kmp.icon.symbol.SuitableForHeavyJacket
import top.yukonga.miuix.kmp.icon.symbol.Tags
import top.yukonga.miuix.kmp.icon.symbol.Timer
import top.yukonga.miuix.kmp.icon.symbol.WorldClock
import top.yukonga.miuix.kmp.icon.symbol.EyeProtection
import top.yukonga.miuix.kmp.icon.symbol.BatteryPowerSavingMode
import top.yukonga.miuix.kmp.icon.symbol.VolumeOff
import top.yukonga.miuix.kmp.icon.symbol.Camera1
import top.yukonga.miuix.kmp.icon.symbol.Recording
import top.yukonga.miuix.kmp.icon.symbol.Wifi73Bars
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.EducationTraining
import top.yukonga.miuix.kmp.icon.symbol.MiHome
import top.yukonga.miuix.kmp.icon.symbol.Ai
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class ModeSymbol(
    val storedValue: String,
    val symbol: VariableSymbol,
    @StringRes val label: Int
)

// Mode.icon remains the persisted key used by the system status icon mapper.
internal val modeSymbols = listOf(
    ModeSymbol("🌙", MiuixIcons.Symbol.Sleep, R.string.mode_symbol_bedtime),
    ModeSymbol("🚗", MiuixIcons.Symbol.Car, R.string.mode_symbol_driving),
    ModeSymbol("💼", MiuixIcons.Symbol.Document, R.string.mode_symbol_work),
    ModeSymbol("🎮", MiuixIcons.Symbol.GameConsole, R.string.mode_symbol_gaming),
    ModeSymbol("📖", MiuixIcons.Symbol.Book, R.string.mode_symbol_reading),
    ModeSymbol("🏠", MiuixIcons.Symbol.HomeScreen, R.string.mode_symbol_home),
    ModeSymbol("💡", MiuixIcons.Symbol.Flashlight, R.string.mode_symbol_light),
    ModeSymbol("📅", MiuixIcons.Symbol.Date, R.string.mode_symbol_calendar),
    ModeSymbol("🎧", MiuixIcons.Symbol.BluetoothHeadphones, R.string.mode_symbol_headphones),
    ModeSymbol("🚶", MiuixIcons.Symbol.Steps, R.string.mode_symbol_walking),
    ModeSymbol("🎨", MiuixIcons.Symbol.HighlighterPen, R.string.mode_symbol_art),
    ModeSymbol("❄️", MiuixIcons.Symbol.SuitableForHeavyJacket, R.string.mode_symbol_winter),
    ModeSymbol("🔕", MiuixIcons.Symbol.QuietMode, R.string.mode_symbol_quiet),
    ModeSymbol("🛠️", MiuixIcons.Symbol.Repair1, R.string.mode_symbol_repair),
    ModeSymbol("🎹", MiuixIcons.Symbol.Audio, R.string.mode_symbol_music),
    ModeSymbol("🎬", MiuixIcons.Symbol.Movie, R.string.mode_symbol_movies),
    ModeSymbol("🌿", MiuixIcons.Symbol.OutdoorSports, R.string.mode_symbol_outdoors),
    ModeSymbol("🖥️", MiuixIcons.Symbol.Computer, R.string.mode_symbol_computer),
    ModeSymbol("🚆", MiuixIcons.Symbol.Location, R.string.mode_symbol_commute),
    ModeSymbol("🍴", MiuixIcons.Symbol.Timer, R.string.mode_symbol_meal),
    ModeSymbol("🛒", MiuixIcons.Symbol.Store, R.string.mode_symbol_shopping),
    ModeSymbol("🐾", MiuixIcons.Symbol.Pet, R.string.mode_symbol_pet),
    ModeSymbol("🎟️", MiuixIcons.Symbol.Tags, R.string.mode_symbol_tickets),
    ModeSymbol("👨‍👩‍👧", MiuixIcons.Symbol.Profile, R.string.mode_symbol_family),
    ModeSymbol("⭐", MiuixIcons.Symbol.Starred, R.string.mode_symbol_star),
    ModeSymbol("⏰", MiuixIcons.Symbol.Alarm, R.string.mode_symbol_alarm),
    ModeSymbol("🧘", MiuixIcons.Symbol.HealthyPhoneUsage, R.string.mode_symbol_focus),
    ModeSymbol("✈️", MiuixIcons.Symbol.WorldClock, R.string.mode_symbol_travel),
    ModeSymbol("📍", MiuixIcons.Symbol.MapAlbum, R.string.mode_symbol_location),
    ModeSymbol("🏋️", MiuixIcons.Symbol.IndoorSports, R.string.mode_symbol_exercise),
    ModeSymbol("miuix:eye-protection", MiuixIcons.Symbol.EyeProtection, R.string.mode_symbol_eye_protection),
    ModeSymbol("miuix:battery-saver", MiuixIcons.Symbol.BatteryPowerSavingMode, R.string.mode_symbol_battery_saver),
    ModeSymbol("miuix:silent", MiuixIcons.Symbol.VolumeOff, R.string.mode_symbol_silent),
    ModeSymbol("miuix:camera", MiuixIcons.Symbol.Camera1, R.string.mode_symbol_camera),
    ModeSymbol("miuix:recording", MiuixIcons.Symbol.Recording, R.string.mode_symbol_recording),
    ModeSymbol("miuix:wi-fi", MiuixIcons.Symbol.Wifi73Bars, R.string.mode_symbol_wifi),
    ModeSymbol("miuix:privacy", MiuixIcons.Symbol.Lock, R.string.mode_symbol_privacy),
    ModeSymbol("miuix:study", MiuixIcons.Symbol.EducationTraining, R.string.mode_symbol_study),
    ModeSymbol("miuix:smart-home", MiuixIcons.Symbol.MiHome, R.string.mode_symbol_smart_home),
    ModeSymbol("miuix:ai", MiuixIcons.Symbol.Ai, R.string.mode_symbol_ai),
)

private val symbolsByValue = modeSymbols.associateBy(ModeSymbol::storedValue)

@Composable
internal fun ModeIcon(
    value: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    tint: Color = MiuixTheme.colorScheme.onSurface
) {
    val symbol = symbolsByValue[value]?.symbol ?: MiuixIcons.Symbol.QuietMode
    Icon(
        painter = rememberSymbolPainter(symbol),
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint
    )
}
