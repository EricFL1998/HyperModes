package com.banana.hypermodes.automation

import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.location.Location
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import androidx.annotation.StringRes
import com.banana.hypermodes.R
import com.banana.hypermodes.protocol.Protocol
import com.banana.hypermodes.utils.HyperLog
import com.banana.hypermodes.utils.SunTimes
import com.banana.hypermodes.utils.HolidayCalendar
import com.banana.hypermodes.bridge.ModeControlBridge
import com.banana.hypermodes.data.SavedThirdPartyAction
import com.banana.hypermodes.thirdparty.ThirdPartyActionDispatch
import com.banana.hypermodes.thirdparty.ThirdPartyExecutionResult
import com.banana.hypermodes.thirdparty.ThirdPartyReasons
import io.github.ericfl1998.hypermodes.sdk.ReceiptStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.text.DateFormatSymbols
import java.time.Clock
import java.util.IllegalFormatException
import java.util.Locale
import java.util.TimeZone
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * 自动化执行引擎，负责解释和执行自动化块。
 *
 * 实现策略：
 * - 应用进程持有的普通权限（WiFi/蓝牙状态查询、DND、音量等）直接用 Android API；
 * - 需要系统级权限的操作（开关无线电、写 Settings 等）统一走 AutomationSystemOps：
 *   system_server 内（SystemAutomationEngine）直接用系统 API 执行；
 *   应用进程（测试/编辑器/触发器）通过 BridgeSystemOps 广播到 system_server 执行。
 *   不再依赖 root shell，也没有降级兜底。
 */
/**
 * 系统特权操作接口。system_server 环境的调用方注入 SystemAutomationEngine 实现；
 * 应用进程默认注入 BridgeSystemOps（广播到 system_server 执行）。
 */
interface AutomationSystemOps {
    /** 暂停/恢复指定应用。返回是否成功。 */
    suspend fun setAppsSuspended(packages: List<String>, suspend: Boolean): Boolean
    /** 开关个人热点（system_server 内用系统 API flip switch）。返回是否成功。 */
    suspend fun setHotspotEnabled(enabled: Boolean): Boolean
    /** 通用写 Settings（namespace: system/secure/global）。返回是否成功。 */
    suspend fun writeSetting(namespace: String, key: String, value: String): Boolean
    /** 开关飞行模式。返回是否成功。 */
    suspend fun setAirplaneEnabled(enabled: Boolean): Boolean
    /** 开关移动数据。返回是否成功。 */
    suspend fun setMobileDataEnabled(enabled: Boolean): Boolean
    /** 开关手电筒。返回是否成功。 */
    suspend fun setFlashlightEnabled(enabled: Boolean): Boolean
    /** 切换默认数据 SIM 卡槽（0/1）。返回是否成功。 */
    suspend fun setPreferredSimSlot(slot: Int): Boolean
    /** 开关防晕车。返回是否成功。 */
    suspend fun setMotionSicknessReliefEnabled(enabled: Boolean): Boolean
    /** 开关 WiFi。返回是否成功。 */
    suspend fun setWifiEnabled(enabled: Boolean): Boolean
    /** 开关蓝牙。返回是否成功。 */
    suspend fun setBluetoothEnabled(enabled: Boolean): Boolean
}

sealed interface AutomationEvent {
    data class IntentReceived(val action: String) : AutomationEvent
    data class Screen(val state: String) : AutomationEvent
    data object Alarm : AutomationEvent
    data class Nfc(val tagId: String) : AutomationEvent
    data class ConnectionChanged(val blockIds: Set<String>) : AutomationEvent
}

internal data class AutomationTriggerState(
    val matches: Boolean,
    val connectionStates: Map<String, Boolean>,
    val hasConnectionChangeTrigger: Boolean
) {
    fun changedConnections(previous: AutomationTriggerState?): Set<String> =
        connectionStates.filter { (id, connected) ->
            previous?.connectionStates?.get(id)?.let { it != connected } == true
        }.keys
}

class AutomationExecutor internal constructor(
    private val context: Context,
    systemOps: AutomationSystemOps?,
    private val clock: Clock
) {
    constructor(context: Context, systemOps: AutomationSystemOps? = null) : this(context, systemOps, Clock.systemUTC())

    private val TAG = "AutomationExecutor"

    /**
     * 特权操作入口：system_server 内注入 SystemAutomationEngine 的实现；
     * 应用进程为 null 时默认走 BridgeSystemOps（广播到 system_server）。
     * 不再有 root shell 兜底。
     */
    private val ops: AutomationSystemOps = systemOps ?: BridgeSystemOps(context)
    private val wifiManager get() = (context.applicationContext ?: context).getSystemService(WifiManager::class.java)

    // The system server supplies a platform Context. Module strings live in the app package.
    private val messageResources by lazy {
        if (context.packageName == Protocol.MODULE_PACKAGE) {
            context.resources
        } else {
            try {
                context.createPackageContext(Protocol.MODULE_PACKAGE, 0).resources
            } catch (_: PackageManager.NameNotFoundException) {
                null
            } catch (_: SecurityException) {
                null
            }
        }
    }

    private fun message(@StringRes resource: Int, vararg arguments: Any?): String =
        messageOrNull(resource, *arguments) ?: "Automation result 0x${resource.toString(16)}"

    private fun messageOrNull(@StringRes resource: Int, vararg arguments: Any?): String? {
        try {
            return messageResources?.getString(resource, *arguments)
        } catch (e: Resources.NotFoundException) {
            Log.w(TAG, "Automation string unavailable", e)
        } catch (e: IllegalFormatException) {
            Log.w(TAG, "Automation string format invalid", e)
        }
        return null
    }

    private fun choiceText(value: String): String =
        value.automationChoiceResource()?.let { messageOrNull(it) } ?: value

    /** 统一把特权操作结果包装成执行结果。 */
    private fun systemResult(ok: Boolean, success: String, failure: String): ExecutionResult =
        if (ok) ExecutionResult(true, success) else ExecutionResult(false, failure)

    private fun toggleResult(ok: Boolean, @StringRes feature: Int, enabled: Boolean): ExecutionResult {
        val status = when {
            !ok -> R.string.automation_execution_setting_failed
            enabled -> R.string.automation_execution_enabled
            else -> R.string.automation_execution_disabled
        }
        return ExecutionResult(ok, message(status, message(feature)))
    }

    private fun matchStatus(met: Boolean): String =
        message(if (met) R.string.automation_execution_matched else R.string.automation_execution_not_matched)

    private fun failureMessage(@StringRes summary: Int, exception: Exception): String =
        logFailure(message(summary), exception)

    private fun settingFailure(@StringRes feature: Int, exception: Exception? = null): String =
        logFailure(message(R.string.automation_execution_setting_failed, message(feature)), exception)

    private fun logFailure(summary: String, exception: Exception?): String {
        if (exception != null) Log.w(TAG, summary, exception)
        return summary
    }

    /**
     * 执行自动化块列表。
     * @param maxSteps 一次执行的步数上限，包含所有嵌套块和循环。
     */
    suspend fun execute(
        blocks: List<AutomationBlock>,
        maxSteps: Long = DEFAULT_MAX_STEPS,
        event: AutomationEvent? = null
    ): ExecutionResult {
        val unsupported = firstUnsupportedBlock(blocks)
        if (unsupported != null) return unsupportedBlockResult(unsupported)
        return execute(blocks, Execution(maxSteps, event))
    }

    private fun firstUnsupportedBlock(blocks: List<AutomationBlock>): AutomationBlock? =
        blocks.firstNotNullOfOrNull { block ->
            if (block.type is BlockType.Unsupported) block
            else firstUnsupportedBlock(block.children) ?: firstUnsupportedBlock(block.elseChildren)
        }

    private fun unsupportedBlockResult(block: AutomationBlock): ExecutionResult =
        ExecutionResult(false, message(R.string.automation_execution_unsupported_block, block.type.id), block.id)

    private suspend fun execute(blocks: List<AutomationBlock>, steps: Execution): ExecutionResult {
        for (block in blocks) {
            val result = executeBlock(block, steps)
            if (!result.success) {
                return result
            }
        }
        return ExecutionResult(success = true, message = message(R.string.automation_execution_completed))
    }

    /**
     * 评估自动化中的触发条件是否全部满足（多个触发块按 AND 组合）。
     * 用于引擎决定是否执行自动化；无触发块时视为恒满足（全局自动化）。
     */
    internal suspend fun evaluateTriggerState(blocks: List<AutomationBlock>): AutomationTriggerState {
        val connectionStates = mutableMapOf<String, Boolean>()
        var hasConnectionChangeTrigger = false
        var matches = true
        val steps = Execution(DEFAULT_MAX_STEPS)
        for (trigger in blocks.asSequence().filter { it.isTriggerBlock() }) {
            currentCoroutineContext().ensureActive()
            if (!steps.consume()) return AutomationTriggerState(false, emptyMap(), hasConnectionChangeTrigger)
            when {
                trigger.isConnectionChangeTrigger() -> {
                    hasConnectionChangeTrigger = true
                    val connected = when (trigger.type) {
                        BlockType.TriggerWifi -> wifiConnection(trigger)?.connected
                        else -> bluetoothConnection(trigger)?.connected
                    }
                    if (connected != null) connectionStates[trigger.id] = connected
                    else matches = false
                }
                trigger.isBroadcastEventTrigger() -> matches = false
                else -> {
                    val result = triggerCondition(trigger)
                    if (!result.success || result.conditionMet != true) matches = false
                }
            }
        }
        return AutomationTriggerState(matches, connectionStates, hasConnectionChangeTrigger)
    }

    private fun AutomationBlock.isBroadcastEventTrigger(): Boolean = type == BlockType.TriggerIntent ||
        type == BlockType.TriggerAlarm || type == BlockType.TriggerScreen || type == BlockType.TriggerNfc

    private fun AutomationBlock.isConnectionChangeTrigger(): Boolean = when (type) {
        BlockType.TriggerWifi -> choiceParam("connect") == "已加入或断开连接"
        BlockType.TriggerBluetooth -> choiceParam("connect") == "已连接或断开连接"
        else -> false
    }

    /**
     * 执行单个块。
     */
    private suspend fun executeBlock(block: AutomationBlock, steps: Execution): ExecutionResult {
        currentCoroutineContext().ensureActive()
        if (!steps.consume()) {
            return ExecutionResult(false, message(R.string.automation_execution_step_limit), block.id)
        }
        HyperLog.d(TAG, "Executing block: ${block.label} (${block.type.id})")

        val result = try {
            dispatchBlock(block, steps)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val summary = message(R.string.automation_execution_block_failed, block.label)
            ExecutionResult(false, logFailure(summary, e))
        }
        return if (result.success || result.blockId != null) result else result.copy(blockId = block.id)
    }

    private suspend fun dispatchBlock(block: AutomationBlock, steps: Execution): ExecutionResult =
        when (block.type) {
            is BlockType.Unsupported -> unsupportedBlockResult(block)
            // ==================== 触发条件 ====================
            is BlockType.TriggerTime,
            is BlockType.TriggerWifi,
            is BlockType.TriggerBluetooth,
            is BlockType.TriggerBattery,
            is BlockType.TriggerCharging,
            is BlockType.TriggerNetwork,
            is BlockType.TriggerMusic,
            is BlockType.TriggerApp,
            is BlockType.TriggerDayOfWeek,
            is BlockType.TriggerIntent,
            is BlockType.TriggerLocation,
            is BlockType.TriggerAlarm,
            is BlockType.TriggerScreen,
            is BlockType.TriggerSun,
            is BlockType.TriggerHoliday,
            is BlockType.TriggerNfc -> executeTrigger(block, steps)

            // ==================== 系统控制 ====================
            is BlockType.ToggleWifi -> executeToggleWifi(block, block.stateExpected())
            is BlockType.ToggleBluetooth -> executeToggleBluetooth(block, block.stateExpected())
            is BlockType.ToggleMobileData -> executeToggleMobileData(block, block.stateExpected())
            is BlockType.ToggleAirplane -> executeToggleAirplane(block, block.stateExpected())
            is BlockType.ToggleHotspot -> executeToggleHotspot(block, block.stateExpected())
            is BlockType.ToggleNfc -> executeToggleNfc(block, block.stateExpected())
            is BlockType.ToggleGps -> executeToggleGps(block, block.stateExpected())
            is BlockType.ToggleFlashlight -> executeToggleFlashlight(block, block.stateExpected())
            is BlockType.ToggleAutoRotate -> executeToggleAutoRotate(block, block.stateExpected())
            is BlockType.ToggleBatterySaver -> executeToggleBatterySaver(block, block.stateExpected())
            is BlockType.SetSilentMode -> executeSetSilentMode(block, block.stateExpected())
            is BlockType.SetDnd -> executeSetDnd(block)
            is BlockType.AdjustVolume -> executeAdjustVolume(block)
            is BlockType.AdjustBrightness -> executeAdjustBrightness(block)
            is BlockType.SetAutoBrightness -> executeSetAutoBrightness(block, block.stateExpected())

            // ==================== 显示 ====================
            is BlockType.SetDarkMode -> executeSetDarkMode(block)
            is BlockType.SetGrayscale -> executeSetGrayscale(block, block.stateExpected())
            is BlockType.SetRaiseToWake -> executeSetRaiseToWake(block, block.stateExpected())
            is BlockType.SetWakeForNotifications -> executeSetWakeForNotifications(block, block.stateExpected())
            is BlockType.SetEyeCare -> executeSetEyeCare(block, block.stateExpected())
            is BlockType.SetRefreshRate -> executeSetRefreshRate(block)
            is BlockType.SetAdaptiveRefreshRatePro -> executeSetAdaptiveRefreshRatePro(block, block.stateExpected())
            is BlockType.SetAod -> executeSetAod(block, block.stateExpected())

            // ==================== 设备 ====================
            is BlockType.SetPerformanceMode -> executeSetPerformanceMode(block)
            is BlockType.Set5g -> executeSet5g(block, block.stateExpected())
            is BlockType.SetPreferredSim -> executeSetPreferredSim(block)
            is BlockType.SetMotionSicknessRelief -> executeSetMotionSicknessRelief(block, block.stateExpected())

            // ==================== 模式 ====================
            is BlockType.SetMode -> executeSetMode(block)

            // ==================== 应用 ====================
            is BlockType.OpenApp -> executeOpenApp(block)
            is BlockType.SuspendApps -> executeSuspendApps(block)
            is BlockType.UnsuspendApps -> executeUnsuspendApps(block)
            is BlockType.SendIntent -> executeSendIntent(block)
            is BlockType.Speak -> executeSpeak(block)
            is BlockType.ThirdPartyAction -> executeThirdPartyAction(block)

            // ==================== 控制流 ====================
            is BlockType.IfCondition -> executeIf(block, steps)
            is BlockType.RepeatCount -> executeRepeatCount(block, steps)
            is BlockType.Wait -> executeWait(block)
            is BlockType.Comment -> ExecutionResult(success = true, message = message(R.string.automation_execution_comment_skipped))

            // ==================== 逻辑运算 ====================
            is BlockType.AndCondition -> executeAnd(block, steps)
            is BlockType.OrCondition -> executeOr(block, steps)

            // ==================== 条件判断 ====================
            is BlockType.CheckWifiState -> checkWifiState(block, expected = block.stateExpected(), label = message(R.string.automation_action_check_wifi))
            is BlockType.CheckBluetoothState -> checkBluetoothState(block, expected = block.stateExpected(), label = message(R.string.automation_action_check_bluetooth))
            is BlockType.CheckBatteryLevel -> checkBatteryLevel(block)
            is BlockType.CheckChargingState -> checkChargingState(block, expected = block.stateExpected(), label = message(R.string.automation_action_check_charging))
            is BlockType.CheckTimeRange -> checkTimeRange(block)
            is BlockType.CheckDayOfWeek -> checkDayOfWeek(block)
            is BlockType.CheckScreenState -> checkScreenState(block, expected = block.stateExpected())
            is BlockType.CheckAirplaneState -> checkAirplaneState(block, expected = block.stateExpected())
            is BlockType.CheckDndState -> checkDndState(block, expected = block.stateExpected())
            is BlockType.CheckSilentState -> checkSilentState(block, expected = block.stateExpected())
            is BlockType.CheckMobileDataState -> checkMobileDataState(block, expected = block.stateExpected())
            is BlockType.CheckNetworkType -> checkNetworkType(block)
            is BlockType.CheckMusicPlaying -> checkMusicPlaying(block, expected = block.stateExpected(), label = message(R.string.automation_action_check_music_playing))
            is BlockType.CheckAppForeground -> checkAppForeground(block)
            is BlockType.CheckAutoRotateState -> checkAutoRotateState(block, expected = block.stateExpected())
            is BlockType.CheckHotspotState -> checkHotspotState(block, expected = block.stateExpected())
            is BlockType.CheckNfcState -> checkNfcState(block, expected = block.stateExpected())
            is BlockType.CheckGpsState -> checkGpsState(block, expected = block.stateExpected())
            is BlockType.CheckVolumeLevel -> checkVolumeLevel(block)
            is BlockType.CheckBrightnessLevel -> checkBrightnessLevel(block)
        }

    /**
     * 触发器块：仅评估触发条件本身，不执行作用域内操作。
     */
    private fun triggerCondition(block: AutomationBlock, event: AutomationEvent? = null): ExecutionResult = when (block.type) {
        is BlockType.TriggerTime -> checkTimeRange(block)
        is BlockType.TriggerWifi -> checkWifiSsid(block)
        is BlockType.TriggerBluetooth -> checkBluetoothDevice(block)
        is BlockType.TriggerBattery -> checkBatteryLevel(block)
        is BlockType.TriggerCharging -> {
            val state = block.choiceParam("state", "开始充电")
            when (state) {
                "充满电" -> {
                    val full = currentBatteryStatus() == BatteryManager.BATTERY_STATUS_FULL
                    ExecutionResult(
                        true,
                        message(if (full) R.string.automation_execution_battery_full else R.string.automation_execution_battery_not_full),
                        conditionMet = full
                    )
                }
                "停止充电" -> checkChargingState(block, expected = false, label = message(R.string.automation_execution_trigger))
                else -> checkChargingState(block, expected = true, label = message(R.string.automation_execution_trigger))
            }
        }
        is BlockType.TriggerNetwork -> checkNetworkType(block)
        is BlockType.TriggerMusic -> checkMusicPlaying(
            block,
            expected = block.choiceParam("state", "开始播放") == "开始播放",
            message(R.string.automation_execution_trigger)
        )
        is BlockType.TriggerApp -> checkAppForeground(block)
        is BlockType.TriggerDayOfWeek -> checkDayOfWeek(block)
        is BlockType.TriggerIntent -> {
            val action = block.stringParam("action")
            val matched = action.isNotBlank() && (event as? AutomationEvent.IntentReceived)?.action == action
            ExecutionResult(
                success = true,
                message = message(if (matched) R.string.automation_execution_intent_received else R.string.automation_execution_intent_waiting, action),
                conditionMet = matched
            )
        }
        is BlockType.TriggerLocation -> checkLocation(block)
        is BlockType.TriggerAlarm -> {
            val matched = event is AutomationEvent.Alarm
            ExecutionResult(
                true,
                message(if (matched) R.string.automation_execution_alarm_ringing else R.string.automation_execution_alarm_waiting),
                conditionMet = matched
            )
        }
        is BlockType.TriggerScreen -> {
            val expected = block.choiceParam("state", "解锁")
            val state = (event as? AutomationEvent.Screen)?.state
            // 锁定与灭屏在 Android 上是同一物理事件（灭屏即上锁），统一匹配
            val matched = when (expected) {
                "锁定" -> state == "灭屏" || state == "锁定"
                else -> state == expected
            }
            ExecutionResult(
                true,
                message(if (matched) R.string.automation_execution_screen_event else R.string.automation_execution_screen_waiting, choiceText(expected)),
                conditionMet = matched
            )
        }
        is BlockType.TriggerSun -> checkSun(block)
        is BlockType.TriggerHoliday -> checkHoliday(block)
        is BlockType.TriggerNfc -> {
            val tagId = block.stringParam("tagId").trim()
            val scanned = (event as? AutomationEvent.Nfc)?.tagId
            val matched = scanned != null && (tagId.isBlank() || scanned.equals(tagId, ignoreCase = true))
            ExecutionResult(
                true,
                if (matched) message(R.string.automation_execution_nfc_scanned, scanned)
                else message(R.string.automation_execution_nfc_waiting),
                conditionMet = matched
            )
        }
        else -> ExecutionResult(false, message(R.string.automation_execution_unknown_trigger))
    }

    /**
     * 执行触发器：条件满足时执行其 children（{} 作用域内操作），
     * 不满足时仅跳过作用域内操作，不影响平级块。
     */
    private suspend fun executeTrigger(block: AutomationBlock, steps: Execution): ExecutionResult {
        val condition = if (block.isConnectionChangeTrigger()) {
            val changed = (steps.event as? AutomationEvent.ConnectionChanged)?.blockIds.orEmpty()
            ExecutionResult(true, message(R.string.automation_execution_trigger), conditionMet = block.id in changed)
        } else {
            triggerCondition(block, steps.event)
        }
        if (!condition.success) return condition
        return if (condition.conditionMet == true) {
            if (block.children.isEmpty()) {
                ExecutionResult(true, message(R.string.automation_execution_no_trigger_actions))
            } else {
                execute(block.children, steps)
            }
        } else {
            ExecutionResult(true, message(R.string.automation_execution_trigger_skipped))
        }
    }

    // ==================== 参数读取辅助 ====================

    private fun AutomationBlock.boolParam(key: String, default: Boolean): Boolean =
        parameters.find { it.key == key }?.let { (it as? BlockParameter.BooleanParam)?.value } ?: default

    private fun AutomationBlock.intParam(key: String, default: Int): Int =
        parameters.find { it.key == key }?.let { (it as? BlockParameter.IntParam)?.value } ?: default

    private fun AutomationBlock.stringParam(key: String, default: String = ""): String =
        parameters.find { it.key == key }?.let { (it as? BlockParameter.StringParam)?.value } ?: default

    private fun AutomationBlock.packageNames(key: String): List<String> =
        stringParam(key).split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun AutomationBlock.choiceParam(key: String, default: String = ""): String =
        parameters.find { it.key == key }?.let { (it as? BlockParameter.ChoiceParam)?.value } ?: default

    /** 从 state 参数（开启/关闭）解析期望布尔状态。 */
    private fun AutomationBlock.stateExpected(default: Boolean = true): Boolean =
        choiceParam("state", if (default) "开启" else "关闭") == "开启"

    // ==================== 系统控制实现 ====================

    private suspend fun executeToggleWifi(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.setWifiEnabled(enabled),
            R.string.wifi_control,
            enabled
        )
    }

    private suspend fun executeToggleBluetooth(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.setBluetoothEnabled(enabled),
            R.string.bluetooth_control,
            enabled
        )
    }

    private suspend fun executeToggleMobileData(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.setMobileDataEnabled(enabled),
            R.string.automation_action_toggle_mobile_data,
            enabled
        )
    }

    private suspend fun executeToggleAirplane(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.setAirplaneEnabled(enabled),
            R.string.airplane_mode,
            enabled
        )
    }

    private suspend fun executeToggleHotspot(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.setHotspotEnabled(enabled),
            R.string.hotspot_control,
            enabled
        )
    }

    private suspend fun executeToggleNfc(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.writeSetting("secure", "nfc_on", if (enabled) "1" else "0"),
            R.string.automation_action_toggle_nfc,
            enabled
        )
    }

    private suspend fun executeToggleGps(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        val mode = if (enabled) 3 else 0 // 3 = 高精度
        return toggleResult(
            ops.writeSetting("secure", Settings.Secure.LOCATION_MODE, mode.toString()),
            R.string.mode_symbol_location,
            enabled
        )
    }

    private suspend fun executeToggleFlashlight(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.setFlashlightEnabled(enabled),
            R.string.automation_action_toggle_flashlight,
            enabled
        )
    }

    private suspend fun executeToggleAutoRotate(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.writeSetting("system", Settings.System.ACCELEROMETER_ROTATION, if (enabled) "1" else "0"),
            R.string.automation_action_toggle_auto_rotate,
            enabled
        )
    }

    private suspend fun executeToggleBatterySaver(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.writeSetting("global", "low_power", if (enabled) "1" else "0"),
            R.string.mode_symbol_battery_saver,
            enabled
        )
    }

    private suspend fun executeSetSilentMode(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        // MIUI silence_mode: 4 = 开启, 0 = 关闭
        return toggleResult(
            ops.writeSetting("system", "silence_mode", if (enabled) "4" else "0"),
            R.string.silent_mode,
            enabled
        )
    }

    private fun executeSetDnd(block: AutomationBlock): ExecutionResult {
        val level = block.choiceParam("level", "仅优先")
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val filter = when (level) {
            "关闭" -> NotificationManager.INTERRUPTION_FILTER_ALL
            "仅闹钟" -> NotificationManager.INTERRUPTION_FILTER_ALARMS
            "仅优先" -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
            "完全静音" -> NotificationManager.INTERRUPTION_FILTER_NONE
            else -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
        }
        return try {
            nm.setInterruptionFilter(filter)
            ExecutionResult(true, message(R.string.automation_execution_setting_value, message(R.string.setting_dnd), choiceText(level)))
        } catch (e: Exception) {
            ExecutionResult(false, settingFailure(R.string.setting_dnd, e))
        }
    }

    private fun executeAdjustVolume(block: AutomationBlock): ExecutionResult {
        val level = block.intParam("level", 50).coerceIn(0, 100)
        val streamName = block.choiceParam("stream", "媒体")
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = when (streamName) {
            "媒体" -> AudioManager.STREAM_MUSIC
            "铃声" -> AudioManager.STREAM_RING
            "通知" -> AudioManager.STREAM_NOTIFICATION
            "闹钟" -> AudioManager.STREAM_ALARM
            else -> AudioManager.STREAM_MUSIC
        }
        return try {
            val max = audioManager.getStreamMaxVolume(stream)
            val target = level * max / 100
            audioManager.setStreamVolume(stream, target, 0)
            ExecutionResult(true, message(R.string.automation_execution_set_volume, choiceText(streamName), level))
        } catch (e: Exception) {
            ExecutionResult(false, settingFailure(R.string.automation_param_volume, e))
        }
    }

    private suspend fun executeAdjustBrightness(block: AutomationBlock): ExecutionResult {
        val level = block.intParam("level", 50).coerceIn(0, 100)
        val value = level * 255 / 100
        return systemResult(
            ops.writeSetting("system", Settings.System.SCREEN_BRIGHTNESS, value.toString()),
            message(R.string.automation_execution_set_brightness, level),
            settingFailure(R.string.automation_param_brightness)
        )
    }

    private suspend fun executeSetAutoBrightness(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.writeSetting("system", Settings.System.SCREEN_BRIGHTNESS_MODE, if (enabled) "1" else "0"),
            R.string.automation_action_set_auto_brightness,
            enabled
        )
    }

    // ==================== 显示实现 ====================

    private suspend fun executeSetDarkMode(block: AutomationBlock): ExecutionResult {
        val enabled = block.choiceParam("state", "深色") == "深色"
        // MIUI 深色模式开关 + 立即生效标记（与 DisplayModeController 一致）
        val ok = ops.writeSetting("system", "dark_mode_enable", if (enabled) "1" else "0") &&
            ops.writeSetting("system", "dark_mode_switch_now", "1")
        return systemResult(
            ok,
            message(R.string.automation_execution_theme_switched, message(if (enabled) R.string.automation_choice_dark else R.string.automation_choice_light)),
            settingFailure(R.string.automation_action_set_dark_mode)
        )
    }

    private suspend fun executeSetGrayscale(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        val ok = ops.writeSetting("secure", "accessibility_display_daltonizer_enabled", if (enabled) "1" else "0") &&
            ops.writeSetting("secure", "accessibility_display_daltonizer", "0")
        return toggleResult(
            ok,
            R.string.grayscale_mode,
            enabled
        )
    }

    private suspend fun executeSetRaiseToWake(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.writeSetting("system", "gesture_wakeup", if (enabled) "1" else "0"),
            R.string.raise_to_wake,
            enabled
        )
    }

    private suspend fun executeSetWakeForNotifications(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.writeSetting("system", "wakeup_for_keyguard_notification", if (enabled) "1" else "0"),
            R.string.wake_for_notifications,
            enabled
        )
    }

    private suspend fun executeSetEyeCare(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.writeSetting("system", "screen_paper_mode_enabled", if (enabled) "1" else "0"),
            R.string.eye_care_mode,
            enabled
        )
    }

    private suspend fun executeSetRefreshRate(block: AutomationBlock): ExecutionResult {
        val rate = block.choiceParam("rate", "60")
        return systemResult(
            ops.writeSetting("secure", "user_refresh_rate", rate),
            message(R.string.automation_execution_set_refresh_rate, rate),
            settingFailure(R.string.automation_param_refresh_rate)
        )
    }

    private suspend fun executeSetAdaptiveRefreshRatePro(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        // mimotion_pwm_enable: 2 = 自适应 Pro, 1 = 关闭
        return toggleResult(
            ops.writeSetting("secure", "mimotion_pwm_enable", if (enabled) "2" else "1"),
            R.string.adaptive_refresh_rate_pro,
            enabled
        )
    }

    private suspend fun executeSetAod(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.writeSetting("secure", "aod_mode", if (enabled) "1" else "0"),
            R.string.aod_option,
            enabled
        )
    }

    // ==================== 设备实现 ====================

    private suspend fun executeSetPerformanceMode(block: AutomationBlock): ExecutionResult {
        val modeName = block.choiceParam("mode", "均衡")
        val mode = when (modeName) {
            "性能" -> 1
            "省电" -> 2
            else -> 0
        }
        return systemResult(
            ops.writeSetting("system", "performance_mode", mode.toString()),
            message(R.string.automation_execution_setting_value, message(R.string.performance_mode), choiceText(modeName)),
            settingFailure(R.string.performance_mode)
        )
    }

    private suspend fun executeSet5g(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.writeSetting("global", "enabled_5g_mode", if (enabled) "1" else "0"),
            R.string.automation_action_set_5g,
            enabled
        )
    }

    private suspend fun executeSetPreferredSim(block: AutomationBlock): ExecutionResult {
        val slotName = block.choiceParam("slot", "SIM 1")
        val slot = if (slotName == "SIM 2") 1 else 0
        return systemResult(
            ops.setPreferredSimSlot(slot),
            message(R.string.automation_execution_sim_switched, message(if (slot == 0) R.string.sim_slot_1 else R.string.sim_slot_2)),
            settingFailure(R.string.preferred_sim)
        )
    }

    private suspend fun executeSetMotionSicknessRelief(block: AutomationBlock, enabled: Boolean): ExecutionResult {
        return toggleResult(
            ops.setMotionSicknessReliefEnabled(enabled),
            R.string.motion_sickness_relief,
            enabled
        )
    }

    // ==================== 模式实现 ====================

    private fun executeSetMode(block: AutomationBlock): ExecutionResult {
        val modeId = block.stringParam("modeId")
        if (modeId.isBlank()) return ExecutionResult(false, message(R.string.automation_execution_missing_mode))
        val enabled = block.stateExpected()
        val succeeded = if (enabled) {
            ModeControlBridge.activateMode(context, modeId)
        } else {
            ModeControlBridge.deactivateMode(context, modeId)
        }
        return systemResult(
            succeeded,
            message(if (enabled) R.string.automation_execution_mode_enabled else R.string.automation_execution_mode_disabled, modeId),
            settingFailure(R.string.automation_action_set_mode)
        )
    }

    // ==================== 应用实现 ====================

    private fun executeOpenApp(block: AutomationBlock): ExecutionResult {
        val packages = block.packageNames("packages")
        if (packages.isEmpty()) return ExecutionResult(false, message(R.string.automation_execution_missing_package))
        val pm = context.packageManager
        var opened = false
        for (pkg in packages) {
            try {
                val intent = pm.getLaunchIntentForPackage(pkg)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    opened = true
                }
            } catch (e: Exception) {
                Log.w(TAG, "openApp failed for $pkg: ${e.message}")
            }
        }
        return if (opened) {
            ExecutionResult(true, message(R.string.automation_execution_opened_apps, packages.joinToString()))
        } else {
            ExecutionResult(false, message(R.string.automation_execution_open_app_failed))
        }
    }

    /** 发送已导入的广播意图。 */
    private fun executeSendIntent(block: AutomationBlock): ExecutionResult {
        val action = block.stringParam("action")
        val packageName = block.stringParam("packageName")
        val intentName = block.stringParam("intentName").ifBlank { message(R.string.automation_execution_intent) }
        if (action.isBlank()) return ExecutionResult(false, message(R.string.automation_execution_empty_intent_action))
        return try {
            if (AutomationIntentDispatch.send(context, action, packageName)) {
                ExecutionResult(true, message(R.string.automation_execution_intent_sent, intentName))
            } else {
                ExecutionResult(false, message(R.string.automation_execution_send_intent_failed))
            }
        } catch (e: Exception) {
            ExecutionResult(false, failureMessage(R.string.automation_execution_send_intent_failed, e))
        }
    }

    private suspend fun executeSuspendApps(block: AutomationBlock): ExecutionResult {
        val packages = block.packageNames("packages")
        if (packages.isEmpty()) return ExecutionResult(false, message(R.string.automation_execution_missing_package))
        return suspendOrUnsuspend(packages, true)
    }

    private suspend fun executeUnsuspendApps(block: AutomationBlock): ExecutionResult {
        val packages = block.packageNames("packages")
        if (packages.isEmpty()) return ExecutionResult(false, message(R.string.automation_execution_missing_package))
        return suspendOrUnsuspend(packages, false)
    }

    private suspend fun suspendOrUnsuspend(packages: List<String>, suspend: Boolean): ExecutionResult {
        return systemResult(
            ops.setAppsSuspended(packages, suspend),
            message(if (suspend) R.string.automation_execution_apps_paused else R.string.automation_execution_apps_resumed, packages.joinToString()),
            message(if (suspend) R.string.automation_execution_pause_apps_failed else R.string.automation_execution_resume_apps_failed)
        )
    }

    // ==================== 控制流实现 ====================

    private suspend fun executeIf(block: AutomationBlock, steps: Execution): ExecutionResult {
        // children[0] 为条件块，children[1..] 为 THEN 分支
        if (block.children.isEmpty()) {
            return ExecutionResult(false, message(R.string.automation_execution_if_missing_condition))
        }
        val condition = block.children.first()
        val result = executeCondition(condition, steps)
        if (!result.success) return result

        return if (result.conditionMet == true) {
            val thenBlocks = block.children.drop(1)
            if (thenBlocks.isEmpty()) ExecutionResult(true, message(R.string.automation_execution_no_matching_actions))
            else execute(thenBlocks, steps)
        } else {
            if (block.elseChildren.isEmpty()) ExecutionResult(true, message(R.string.automation_execution_no_else_actions))
            else execute(block.elseChildren, steps)
        }
    }

    private suspend fun executeRepeatCount(block: AutomationBlock, steps: Execution): ExecutionResult {
        val count = block.intParam("count", 1)
        return repeatLoop(block, count, steps)
    }

    private suspend fun repeatLoop(block: AutomationBlock, count: Int, steps: Execution): ExecutionResult {
        val children = block.children
        if (children.isEmpty()) return ExecutionResult(true, message(R.string.automation_execution_repeat_empty))
        for (i in 1..count) {
            val result = execute(children, steps)
            if (!result.success) {
                return ExecutionResult(
                    success = false,
                    message = message(R.string.automation_execution_repeat_failed, i, result.message),
                    blockId = result.blockId
                )
            }
        }
        return ExecutionResult(true, message(R.string.automation_execution_repeat_completed, count))
    }

    private suspend fun executeWait(block: AutomationBlock): ExecutionResult {
        val seconds = block.intParam("seconds", 1).coerceIn(0, 3600)
        delay(seconds * 1000L)
        return ExecutionResult(true, message(R.string.automation_execution_waited, seconds))
    }

    // ==================== 逻辑运算实现 ====================

    private suspend fun executeAnd(block: AutomationBlock, steps: Execution): ExecutionResult {
        if (block.children.isEmpty()) return missingLogicConditions()
        for (child in block.children) {
            val result = executeCondition(child, steps)
            if (!result.success) return result
            if (result.conditionMet == false) {
                return ExecutionResult(true, message(R.string.automation_execution_and_failed), conditionMet = false)
            }
        }
        return ExecutionResult(true, message(R.string.automation_execution_and_matched), conditionMet = true)
    }

    private suspend fun executeOr(block: AutomationBlock, steps: Execution): ExecutionResult {
        if (block.children.isEmpty()) return missingLogicConditions()
        for (child in block.children) {
            val result = executeCondition(child, steps)
            if (!result.success) return result
            if (result.conditionMet == true) {
                return ExecutionResult(true, message(R.string.automation_execution_or_matched), conditionMet = true)
            }
        }
        return ExecutionResult(true, message(R.string.automation_execution_or_failed), conditionMet = false)
    }

    private fun missingLogicConditions(): ExecutionResult =
        ExecutionResult(false, message(R.string.automation_execution_missing_logic_conditions))

    private suspend fun executeCondition(block: AutomationBlock, steps: Execution): ExecutionResult {
        if (!block.isConditionBlock()) {
            return ExecutionResult(false, message(R.string.automation_execution_invalid_condition, block.label), block.id)
        }
        return executeBlock(block, steps)
    }

    // ==================== 条件判断实现 ====================

    private fun checkWifiState(block: AutomationBlock, expected: Boolean, label: String = message(R.string.automation_action_check_wifi)): ExecutionResult {
        val actual = wifiManager?.isWifiEnabled == true
        return conditionResult(label, actual, expected)
    }

    private fun checkBluetoothState(block: AutomationBlock, expected: Boolean, label: String = message(R.string.automation_action_check_bluetooth)): ExecutionResult {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        val actual = adapter?.isEnabled ?: false
        return conditionResult(label, actual, expected)
    }

    private data class ConnectionStatus(val connected: Boolean, val label: String)

    private fun bluetoothConnection(block: AutomationBlock): ConnectionStatus? {
        val expectedDevice = block.stringParam("device").trim()
        // The picker stores the displayed name together with the stable address.
        val expectedAddress = expectedDevice.substringAfterLast('|').trim().uppercase(Locale.ROOT)
            .takeIf(BluetoothAdapter::checkBluetoothAddress)
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        return try {
            val connectedDevices =
                adapter?.bondedDevices
                    ?.filter { isDeviceConnected(it) }
                    ?.map { it.address to it.name }
                    .orEmpty()
            val connected = if (expectedDevice.isBlank()) connectedDevices.isNotEmpty() else {
                connectedDevices.any { (address, name) ->
                    if (expectedAddress != null) address.equals(expectedAddress, ignoreCase = true)
                    else name.equals(expectedDevice, ignoreCase = true)
                }
            }
            val label = connectedDevices.joinToString { (address, name) -> name ?: address }
                .ifEmpty { message(R.string.automation_execution_no_devices) }
            ConnectionStatus(connected, label)
        } catch (e: SecurityException) {
            Log.w(TAG, "Bluetooth connection status unavailable", e)
            null
        } catch (e: Exception) {
            Log.w(TAG, "Bluetooth connection query failed", e)
            null
        }
    }

    private fun checkBluetoothDevice(block: AutomationBlock): ExecutionResult {
        val status = bluetoothConnection(block)
            ?: return ExecutionResult(false, message(R.string.automation_action_trigger_bluetooth), block.id)
        val met = status.connected == (block.choiceParam("connect", "已连接") == "已连接")
        return ExecutionResult(
            true,
            message(R.string.automation_execution_bluetooth_trigger_status, status.label, matchStatus(met)),
            conditionMet = met
        )
    }

    @androidx.annotation.RequiresPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
    private fun isDeviceConnected(device: BluetoothDevice): Boolean =
        device.isConnected(BluetoothDevice.TRANSPORT_BREDR) || device.isConnected(BluetoothDevice.TRANSPORT_LE)

    private fun checkBatteryLevel(block: AutomationBlock): ExecutionResult {
        val operator = block.choiceParam("operator", "大于")
            .let {
                // TriggerBattery 用「高于/低于」，CheckBatteryLevel 用「大于/小于/等于」，
                // 统一归一化到 compareInt 认识的三种运算符，否则「高于」会恒为 false。
                when (it) {
                    "高于" -> "大于"
                    "低于" -> "小于"
                    else -> it
                }
            }
        val level = block.intParam("level", 50)
        val actual = currentBatteryLevel()
        if (actual !in 0..100) {
            return ExecutionResult(false, message(R.string.automation_execution_battery_unavailable))
        }
        val met = compareInt(actual, level, operator)
        return ExecutionResult(
            success = true,
            message = message(R.string.automation_execution_battery_check, actual, choiceText(operator), level),
            conditionMet = met
        )
    }

    private fun checkChargingState(block: AutomationBlock, expected: Boolean, label: String = message(R.string.automation_action_check_charging)): ExecutionResult {
        val status = currentBatteryStatus()
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        return conditionResult(label, charging, expected)
    }

    private fun checkTimeRange(block: AutomationBlock): ExecutionResult {
        val isTrigger = block.type == BlockType.TriggerTime
        val start = block.stringParam("start", if (isTrigger) "" else "00:00")
        // The current time trigger configures one time. Older saved ranges can include an end.
        val end = block.stringParam("end", if (isTrigger) "" else "23:59")
            .ifBlank { if (isTrigger) start else "23:59" }
        val startMin = parseMinutes(start)
        val endMin = parseMinutes(end)
        if (startMin == null || endMin == null) {
            return ExecutionResult(false, message(R.string.automation_execution_invalid_time))
        }
        val now = Calendar.getInstance().apply { timeInMillis = clock.millis() }
        val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)

        val inTimeRange = if (startMin <= endMin) {
            nowMin in startMin..endMin
        } else {
            // 跨午夜（如 22:00 - 06:00）
            nowMin >= startMin || nowMin <= endMin
        }

        // 星期过滤（时间触发块的"重复"参数：每天/工作日/周末）
        val repeat = block.choiceParam("repeat", "每天")
        val today = now.get(Calendar.DAY_OF_WEEK)
        val isWeekend = today == Calendar.SATURDAY || today == Calendar.SUNDAY
        val dayOk = when (repeat) {
            "工作日" -> !isWeekend
            "周末" -> isWeekend
            else -> true // 每天或未设置
        }

        val met = inTimeRange && dayOk
        return ExecutionResult(
            success = true,
            message = message(
                R.string.automation_execution_check_time,
                "${pad(now.get(Calendar.HOUR_OF_DAY))}:${pad(now.get(Calendar.MINUTE))}",
                start,
                end,
                choiceText(repeat),
                matchStatus(met)
            ),
            conditionMet = met
        )
    }

    private fun checkWifiSsid(block: AutomationBlock): ExecutionResult {
        val status = wifiConnection(block)
            ?: return ExecutionResult(false, message(R.string.automation_action_trigger_wifi), block.id)
        val met = status.connected == (block.choiceParam("connect", "已加入") == "已加入")
        return ExecutionResult(
            true,
            message(R.string.automation_execution_wifi_trigger_status, status.label, matchStatus(met)),
            conditionMet = met
        )
    }

    @Suppress("DEPRECATION")
    private fun wifiConnection(block: AutomationBlock): ConnectionStatus? {
        val wifi = wifiManager ?: return null
        val expectedSsid = block.stringParam("ssid").trim().removeSurrounding("\"")
        return try {
            val info = wifi.connectionInfo
            val ssid = info?.ssid.visibleSsid() ?: info?.networkId?.takeIf { it >= 0 }?.let { networkId ->
                try {
                    wifi.configuredNetworks?.firstOrNull { it.networkId == networkId }?.SSID.visibleSsid()
                } catch (_: SecurityException) {
                    null
                }
            }
            if (ssid != null) return ConnectionStatus(expectedSsid.isBlank() || ssid == expectedSsid, ssid)

            // SSID and network ID may be redacted even while a Wi-Fi network is active.
            val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return null
            val connected = (info?.networkId ?: -1) >= 0 || connectivity.allNetworks.any { network ->
                connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            }
            if (connected && expectedSsid.isNotBlank()) return null
            val label = if (connected) message(R.string.automation_choice_connected) else message(R.string.automation_choice_disconnected)
            ConnectionStatus(connected, label)
        } catch (e: SecurityException) {
            Log.w(TAG, "Wi-Fi connection status unavailable", e)
            null
        } catch (e: Exception) {
            Log.w(TAG, "Wi-Fi connection query failed", e)
            null
        }
    }

    private fun String?.visibleSsid(): String? =
        this?.removeSurrounding("\"")?.takeUnless { it.isBlank() || it == WifiManager.UNKNOWN_SSID }

    private fun checkDayOfWeek(block: AutomationBlock): ExecutionResult {
        val days = block.choiceParam("days", "每天")
        val today = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        val isWeekend = today == Calendar.SATURDAY || today == Calendar.SUNDAY
        val met = when (days) {
            "周一至周五" -> !isWeekend
            "周末" -> isWeekend
            else -> true
        }
        return ExecutionResult(true, message(R.string.automation_execution_weekday_check, weekdayName(today), matchStatus(met)), conditionMet = met)
    }

    private fun checkScreenState(block: AutomationBlock, expected: Boolean): ExecutionResult {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val actual = pm.isInteractive
        return conditionResult(message(R.string.automation_action_check_screen), actual, expected)
    }

    private fun checkAirplaneState(block: AutomationBlock, expected: Boolean): ExecutionResult {
        val actual = Settings.Global.getInt(
            context.contentResolver,
            Settings.Global.AIRPLANE_MODE_ON,
            0
        ) == 1
        return conditionResult(message(R.string.airplane_mode), actual, expected)
    }

    private fun checkDndState(block: AutomationBlock, expected: Boolean): ExecutionResult {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val actual = nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        return conditionResult(message(R.string.setting_dnd), actual, expected)
    }

    private fun checkSilentState(block: AutomationBlock, expected: Boolean): ExecutionResult {
        val actual = Settings.System.getInt(context.contentResolver, "silence_mode", 0) == 4
        return conditionResult(message(R.string.silent_mode), actual, expected)
    }

    private fun checkMobileDataState(block: AutomationBlock, expected: Boolean): ExecutionResult {
        val actual = Settings.Global.getInt(context.contentResolver, "mobile_data", 0) == 1
        return conditionResult(message(R.string.automation_action_toggle_mobile_data), actual, expected)
    }

    private fun checkNetworkType(block: AutomationBlock): ExecutionResult {
        val expected = block.choiceParam("type", "WiFi")
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return ExecutionResult(
            true, message(R.string.automation_choice_no_network), conditionMet = (expected == "无网络")
        )
        val caps = cm.getNetworkCapabilities(network) ?: return ExecutionResult(
            true, message(R.string.automation_choice_no_network), conditionMet = (expected == "无网络")
        )
        val actual = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动数据"
            else -> "无网络"
        }
        val met = actual == expected
        return ExecutionResult(true, message(R.string.automation_execution_network_check, choiceText(actual)), conditionMet = met)
    }

    private fun checkMusicPlaying(block: AutomationBlock, expected: Boolean, label: String = message(R.string.automation_action_check_music_playing)): ExecutionResult {
        val playing = context.getSystemService(AudioManager::class.java)?.isMusicActive == true
        return conditionResult(label, playing, expected)
    }

    private fun checkAppForeground(block: AutomationBlock): ExecutionResult {
        val packages = block.packageNames("package")
        if (packages.isEmpty()) return ExecutionResult(false, message(R.string.automation_execution_missing_package))
        val foreground = foregroundPackage()
        val actual = foreground in packages
        return ExecutionResult(
            true,
            message(
                if (actual) R.string.automation_execution_app_foreground else R.string.automation_execution_app_background,
                if (actual) foreground else packages.joinToString()
            ),
            conditionMet = actual
        )
    }

    private fun checkAutoRotateState(block: AutomationBlock, expected: Boolean): ExecutionResult {
        val actual = Settings.System.getInt(
            context.contentResolver,
            Settings.System.ACCELEROMETER_ROTATION,
            0
        ) == 1
        return conditionResult(message(R.string.automation_action_toggle_auto_rotate), actual, expected)
    }

    private fun checkHotspotState(block: AutomationBlock, expected: Boolean): ExecutionResult {
        val actual = try {
            val wifiManager = wifiManager ?: return ExecutionResult(false, message(R.string.hotspot_control), block.id)
            wifiManager.javaClass.getMethod("isWifiApEnabled").invoke(wifiManager) as Boolean
        } catch (e: Exception) {
            false
        }
        return conditionResult(message(R.string.hotspot_control), actual, expected)
    }

    private fun checkNfcState(block: AutomationBlock, expected: Boolean): ExecutionResult {
        val actual = Settings.Secure.getInt(context.contentResolver, "nfc_on", 0) == 1
        return conditionResult(message(R.string.automation_action_toggle_nfc), actual, expected)
    }

    private fun checkGpsState(block: AutomationBlock, expected: Boolean): ExecutionResult {
        val actual = Settings.Secure.getInt(
            context.contentResolver,
            Settings.Secure.LOCATION_MODE,
            Settings.Secure.LOCATION_MODE_OFF
        ) != Settings.Secure.LOCATION_MODE_OFF
        return conditionResult(message(R.string.mode_symbol_location), actual, expected)
    }

    private fun checkVolumeLevel(block: AutomationBlock): ExecutionResult {
        val operator = block.choiceParam("operator", "大于")
        val level = block.intParam("level", 50)
        val streamName = block.choiceParam("stream", "媒体")
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = when (streamName) {
            "媒体" -> AudioManager.STREAM_MUSIC
            "铃声" -> AudioManager.STREAM_RING
            "通知" -> AudioManager.STREAM_NOTIFICATION
            "闹钟" -> AudioManager.STREAM_ALARM
            else -> AudioManager.STREAM_MUSIC
        }
        val max = audioManager.getStreamMaxVolume(stream)
        val current = audioManager.getStreamVolume(stream)
        val actualPct = if (max > 0) current * 100 / max else 0
        val met = compareInt(actualPct, level, operator)
        return ExecutionResult(
            true,
            message(R.string.automation_execution_volume_check, choiceText(streamName), actualPct, choiceText(operator), level),
            conditionMet = met
        )
    }

    private fun checkBrightnessLevel(block: AutomationBlock): ExecutionResult {
        val operator = block.choiceParam("operator", "大于")
        val level = block.intParam("level", 50)
        val raw = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        val actualPct = raw * 100 / 255
        val met = compareInt(actualPct, level, operator)
        return ExecutionResult(
            true,
            message(R.string.automation_execution_brightness_check, actualPct, choiceText(operator), level),
            conditionMet = met
        )
    }

    /** 位置触发：当前已知位置是否在目标围栏内（按 transition 判断进入/离开）。 */
    private fun checkLocation(block: AutomationBlock): ExecutionResult {
        val lat = block.stringParam("latitude").toDoubleOrNull()
        val lng = block.stringParam("longitude").toDoubleOrNull()
        if (lat == null || lng == null) {
            return ExecutionResult(false, message(R.string.automation_execution_missing_coordinates))
        }
        val radius = block.intParam("radius", 500)
        val transition = block.choiceParam("transition", "进入")
        val current = lastKnownLocation() ?: return ExecutionResult(
            true,
            message(R.string.automation_execution_location_waiting),
            conditionMet = false
        )
        val results = FloatArray(1)
        Location.distanceBetween(current.latitude, current.longitude, lat, lng, results)
        val inside = results[0] <= radius
        val met = if (transition == "离开") !inside else inside
        return ExecutionResult(
            true,
            message(
                R.string.automation_execution_location_check,
                results[0].toInt(),
                message(if (inside) R.string.automation_execution_inside_geofence else R.string.automation_execution_outside_geofence),
                choiceText(transition),
                matchStatus(met)
            ),
            conditionMet = met
        )
    }

    /** 日出/日落触发：当前时间是否到达指定事件时间（±偏移）。 */
    private fun checkSun(block: AutomationBlock): ExecutionResult {
        val event = block.choiceParam("event", "日出")
        val offset = block.intParam("offset", 0)
        val lat = block.stringParam("latitude").toDoubleOrNull()
            ?: lastKnownLocation()?.latitude ?: return ExecutionResult(
                true,
                message(R.string.automation_execution_sun_missing_location, choiceText(event)),
                conditionMet = false
            )
        val lng = block.stringParam("longitude").toDoubleOrNull()
            ?: lastKnownLocation()?.longitude ?: return ExecutionResult(
                true,
                message(R.string.automation_execution_sun_missing_location, choiceText(event)),
                conditionMet = false
            )

        val now = Calendar.getInstance()
        val tzOffset = TimeZone.getDefault().getOffset(now.timeInMillis) / 60_000
        val result = SunTimes.compute(
            now.get(Calendar.YEAR),
            now.get(Calendar.MONTH) + 1,
            now.get(Calendar.DAY_OF_MONTH),
            lat,
            lng,
            tzOffset
        )
        val eventMinutes = when (event) {
            "日落" -> result.sunsetMinutes
            else -> result.sunriseMinutes
        } ?: return ExecutionResult(
            true,
            message(R.string.automation_execution_sun_no_event, choiceText(event)),
            conditionMet = false
        )

        val target = (eventMinutes + offset + 1440) % 1440
        val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        val met = nowMin >= target
        val targetH = (target.toInt() / 60) % 24
        val targetM = target.toInt() % 60
        return ExecutionResult(
            true,
            message(
                R.string.automation_execution_sun_check,
                choiceText(event),
                "${pad(targetH)}:${pad(targetM)}",
                offset,
                "${pad(now.get(Calendar.HOUR_OF_DAY))}:${pad(now.get(Calendar.MINUTE))}",
                message(if (met) R.string.automation_execution_sun_time_reached else R.string.automation_execution_sun_time_pending)
            ),
            conditionMet = met
        )
    }

    /** 节假日/工作日触发。 */
    private fun checkHoliday(block: AutomationBlock): ExecutionResult {
        val kind = block.choiceParam("kind", "工作日")
        // 与小米闹钟同源：每日一次从官方接口刷新节假日/调休表（内置表兜底）
        HolidayCalendar.refreshIfStale(context)
        val now = Calendar.getInstance()
        val isWorkday = HolidayCalendar.isWorkday(now)
        val met = if (kind == "节假日") !isWorkday else isWorkday
        return ExecutionResult(
            true,
            message(
                R.string.automation_execution_holiday_check,
                message(if (isWorkday) R.string.holiday_kind_workday else R.string.holiday_kind_holiday),
                choiceText(kind),
                matchStatus(met)
            ),
            conditionMet = met
        )
    }

    /** 最近一次已知位置（GPS → 网络 → 被动）。 */
    private fun lastKnownLocation(): Location? {
        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                ?: return null
            listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            ).firstNotNullOfOrNull { provider ->
                @Suppress("MissingPermission")
                lm.getLastKnownLocation(provider)
            }
        } catch (e: Exception) {
            Log.w(TAG, "lastKnownLocation failed: ${e.message}")
            null
        }
    }

    /** TTS 朗读：等待语音引擎初始化后朗读文本，读完释放引擎。 */
    private suspend fun executeThirdPartyAction(block: AutomationBlock): ExecutionResult {
        val ref = (block.parameters.firstOrNull { it.key == "action" } as? BlockParameter.ActionRefParam)?.action
            ?: return ExecutionResult(
                false,
                message(R.string.third_party_exec_missing),
                block.id
            )
        val result = try {
            withContext(Dispatchers.IO) {
                ThirdPartyActionDispatch.execute(context, ref, "automation")
            }
        } catch (e: Exception) {
            return ExecutionResult(
                false,
                logFailure(message(R.string.third_party_exec_failed, e.message ?: ""), e),
                block.id
            )
        }
        return when (result) {
            is ThirdPartyExecutionResult.Receipt -> when (result.receipt.status) {
                ReceiptStatus.SUCCESS -> ExecutionResult(
                    true,
                    result.receipt.message?.takeIf { it.isNotBlank() }
                        ?: message(R.string.third_party_exec_success),
                    block.id
                )
                ReceiptStatus.INVALID_ARGUMENT -> ExecutionResult(
                    false,
                    message(
                        R.string.third_party_exec_invalid_argument,
                        result.receipt.fieldId ?: "",
                        result.receipt.message ?: ""
                    ),
                    block.id
                )
                ReceiptStatus.UNSUPPORTED_ACTION -> ExecutionResult(
                    false,
                    message(R.string.third_party_exec_unsupported),
                    block.id
                )
                ReceiptStatus.USER_ACTION_REQUIRED -> ExecutionResult(
                    false,
                    message(
                        R.string.third_party_exec_user_action,
                        result.receipt.message ?: ""
                    ),
                    block.id
                )
                else -> ExecutionResult(
                    false,
                    message(
                        R.string.third_party_exec_failed,
                        result.receipt.message ?: result.receipt.status
                    ),
                    block.id
                )
            }
            is ThirdPartyExecutionResult.NotExecuted -> ExecutionResult(
                false,
                when (result.reason) {
                    ThirdPartyReasons.NOT_AUTHORIZED ->
                        message(R.string.third_party_exec_not_authorized)
                    ThirdPartyReasons.APP_NOT_INSTALLED ->
                        message(R.string.third_party_exec_app_not_installed)
                    ThirdPartyReasons.INVALID_ARGUMENT -> message(
                        R.string.third_party_exec_invalid_argument,
                        result.fieldId ?: "",
                        result.message ?: ""
                    )
                    else -> message(
                        R.string.third_party_exec_not_executed,
                        result.reason
                    )
                },
                block.id
            )
            is ThirdPartyExecutionResult.Unknown -> ExecutionResult(
                false,
                message(R.string.third_party_exec_unknown),
                block.id
            )
        }
    }

    private suspend fun executeSpeak(block: AutomationBlock): ExecutionResult {
        val text = block.stringParam("text").trim()
        if (text.isBlank()) return ExecutionResult(false, message(R.string.automation_execution_tts_no_text))

        var tts: TextToSpeech? = null
        return try {
            val initResult = withTimeoutOrNull(4000L) {
                suspendCancellableCoroutine<Int> { cont ->
                    tts = TextToSpeech(context) { status ->
                        if (cont.isActive) cont.resume(status)
                    }
                    cont.invokeOnCancellation { runCatching { tts?.shutdown() } }
                }
            }
            val engine = tts
            if (initResult == null) return ExecutionResult(false, message(R.string.automation_execution_tts_timeout))
            if (initResult != TextToSpeech.SUCCESS || engine == null) {
                return ExecutionResult(false, message(R.string.automation_execution_tts_init_failed))
            }
            engine.language = Locale.getDefault()
            val spoken = withTimeoutOrNull(120_000L) { speakAndWait(engine, text) } == true
            ExecutionResult(
                spoken,
                if (spoken) message(R.string.automation_execution_tts_spoken, text) else message(R.string.automation_execution_tts_failed)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ExecutionResult(false, failureMessage(R.string.automation_execution_tts_failed, e))
        } finally {
            runCatching { tts?.shutdown() }
        }
    }

    private suspend fun speakAndWait(engine: TextToSpeech, text: String): Boolean =
        suspendCancellableCoroutine { continuation ->
            val completed = AtomicBoolean()
            fun finish(success: Boolean) {
                if (completed.compareAndSet(false, true) && continuation.isActive) {
                    continuation.resume(success)
                }
            }

            val utterance = "hypermodes_speak"
            val listenerResult = engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == utterance) finish(true)
                }
                @Deprecated("Implementing the compatibility callback required by Android")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == utterance) finish(false)
                }
                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    if (utteranceId == utterance) finish(false)
                }
            })
            if (listenerResult != TextToSpeech.SUCCESS ||
                engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utterance) != TextToSpeech.SUCCESS
            ) finish(false)
        }

    // ==================== 内部工具 ====================

    private fun conditionResult(label: String, actual: Boolean, expected: Boolean): ExecutionResult {
        val met = actual == expected
        return ExecutionResult(
            success = true,
            message = message(R.string.automation_execution_condition_status, label, matchStatus(met)),
            conditionMet = met
        )
    }

    private fun compareInt(actual: Int, target: Int, operator: String): Boolean = when (operator) {
        "大于" -> actual > target
        "小于" -> actual < target
        "等于" -> actual == target
        else -> false
    }

    private fun currentBatteryLevel(): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    }

    private fun currentBatteryStatus(): Int {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS)
    }

    private fun parseMinutes(hhmm: String): Int? {
        val parts = hhmm.trim().split(':')
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    private fun pad(v: Int) = v.toString().padStart(2, '0')

    private fun weekdayName(day: Int): String {
        val locale = messageResources?.configuration?.locales?.get(0) ?: Locale.getDefault()
        return DateFormatSymbols.getInstance(locale).weekdays[day]
    }

    private fun foregroundPackage(): String? {
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            @Suppress("DEPRECATION")
            return am.runningAppProcesses
                ?.asSequence()
                ?.filter { it.importance <= android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE }
                ?.minByOrNull { it.importance }
                ?.processName
                ?.substringBefore(':')
        } catch (e: Exception) {
            Log.w(TAG, "foregroundPackage failed: ${e.message}")
        }
        return null
    }

    companion object {
        private const val TAG = "AutomationExecutor"
        private const val DEFAULT_MAX_STEPS = 10_000L
    }

    private class Execution(private var remaining: Long, val event: AutomationEvent? = null) {
        fun consume(): Boolean {
            if (remaining <= 0) return false
            remaining--
            return true
        }
    }
}

/**
 * 执行结果
 */
data class ExecutionResult(
    val success: Boolean,
    val message: String,
    val blockId: String? = null,
    val conditionMet: Boolean? = null // 用于条件判断块
)

/** 是否为触发条件块（自动化流程中的"当...时"门控）。 */
fun AutomationBlock.isTriggerBlock(): Boolean = when (type) {
    is BlockType.TriggerTime,
    is BlockType.TriggerWifi,
    is BlockType.TriggerBluetooth,
    is BlockType.TriggerBattery,
    is BlockType.TriggerCharging,
    is BlockType.TriggerNetwork,
    is BlockType.TriggerMusic,
    is BlockType.TriggerApp,
    is BlockType.TriggerDayOfWeek,
    is BlockType.TriggerIntent,
    is BlockType.TriggerLocation,
    is BlockType.TriggerAlarm,
    is BlockType.TriggerScreen,
    is BlockType.TriggerSun,
    is BlockType.TriggerHoliday,
    is BlockType.TriggerNfc -> true
    else -> false
}

internal fun AutomationBlock.isConditionBlock(): Boolean = when (type) {
    BlockType.AndCondition, BlockType.OrCondition -> true
    is BlockType.Unsupported -> false
    else -> type.id.startsWith("check_")
}
