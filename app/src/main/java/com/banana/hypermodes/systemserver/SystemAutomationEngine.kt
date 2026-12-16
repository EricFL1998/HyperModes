package com.banana.hypermodes.systemserver

import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import com.banana.hypermodes.hook.isFromDeskClock
import com.banana.hypermodes.protocol.Protocol
import com.banana.hypermodes.utils.HyperLog
import com.banana.hypermodes.automation.AutomationExecutor
import com.banana.hypermodes.automation.AutomationBlock
import com.banana.hypermodes.automation.AutomationEvent
import com.banana.hypermodes.automation.AutomationStore
import com.banana.hypermodes.automation.AutomationSystemOps
import com.banana.hypermodes.automation.AutomationTriggerState
import com.banana.hypermodes.automation.BlockParameter
import com.banana.hypermodes.automation.BlockType
import com.banana.hypermodes.automation.isTriggerBlock
import com.banana.hypermodes.systemserver.executor.HotspotController
import com.banana.hypermodes.systemserver.executor.SystemOpsExecutor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * 自动化触发引擎（system_server 版，零进程）。
 *
 * 与应用进程的 AutomationTriggerEngine 职责相同，但运行在 system_server 内：
 * - 监听 Settings.Global["hypermodes_automations_config"] 配置变化
 * - 注册系统事件接收器（时间、WiFi、蓝牙、电量、充电、网络）
 * - 对含触发块的启用自动化做边沿触发评估，条件满足时执行一次
 *
 * 应用被杀后触发依然生效，符合项目零进程架构。
 */
class SystemAutomationEngine(private val context: Context) {

    private val hotspotController = HotspotController(context)
    private val systemOpsExecutor = SystemOpsExecutor(context)

    /** system_server 内的特权操作：全部直接调控制器，无 root 兜底。 */
    private val systemOps = object : AutomationSystemOps {
        override suspend fun setAppsSuspended(packages: List<String>, suspend: Boolean): Boolean {
            return systemOpsExecutor.setAppsSuspended(packages, suspend)
        }

        override suspend fun setHotspotEnabled(enabled: Boolean): Boolean {
            return try {
                hotspotController.setHotspotEnabled(enabled)
            } catch (t: Throwable) {
                Log.w(TAG, "setHotspotEnabled failed: ${t.message}")
                false
            }
        }

        override suspend fun writeSetting(namespace: String, key: String, value: String): Boolean {
            return systemOpsExecutor.writeSetting(namespace, key, value)
        }

        override suspend fun setAirplaneEnabled(enabled: Boolean): Boolean {
            return systemOpsExecutor.setAirplaneEnabled(enabled)
        }

        override suspend fun setMobileDataEnabled(enabled: Boolean): Boolean {
            return systemOpsExecutor.setMobileDataEnabled(enabled)
        }

        override suspend fun setFlashlightEnabled(enabled: Boolean): Boolean {
            return systemOpsExecutor.setFlashlightEnabled(enabled)
        }

        override suspend fun setPreferredSimSlot(slot: Int): Boolean {
            return systemOpsExecutor.setPreferredSimSlot(slot)
        }

        override suspend fun setMotionSicknessReliefEnabled(enabled: Boolean): Boolean {
            return systemOpsExecutor.setMotionSicknessReliefEnabled(enabled)
        }

        override suspend fun setWifiEnabled(enabled: Boolean): Boolean {
            return systemOpsExecutor.setWifiEnabled(enabled)
        }

        override suspend fun setBluetoothEnabled(enabled: Boolean): Boolean {
            return systemOpsExecutor.setBluetoothEnabled(enabled)
        }
    }

    private val executor = AutomationExecutor(context, systemOps)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val evaluationRequests = Channel<Unit>(Channel.CONFLATED)
    private val registeredReceivers = mutableSetOf<BroadcastReceiver>()

    private var observerRegistered = false
    private var intentReceiver: BroadcastReceiver? = null
    private var dynamicIntentActions: Set<String> = emptySet()
    private var systemIntentActions: Set<String> = emptySet()

    private val configObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            if (!observerRegistered) return
            HyperLog.i(TAG, "自动化配置变化，重新评估")
            refreshIntentActions()
            evaluateAll()
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            val action = intent.action ?: return
            when (action) {
                Intent.ACTION_SCREEN_ON -> handleScreenEvent("亮屏")
                // 灭屏即锁定（Android 默认灭屏即上锁），锁定触发复用灭屏事件
                Intent.ACTION_SCREEN_OFF -> handleScreenEvent("灭屏")
                Intent.ACTION_USER_PRESENT -> handleScreenEvent("解锁")
                Protocol.ACTION_ALARM_RINGING -> {
                    val sentFromPackage = getSentFromPackage()
                    val sentFromUid = getSentFromUid()
                    if (isFromDeskClock(c, sentFromPackage, sentFromUid)) {
                        handleAlarmEvent()
                    } else {
                        HyperLog.w(TAG, "Rejected alarm ringing signal from package=$sentFromPackage uid=$sentFromUid")
                    }
                    return
                }
                Intent.ACTION_TIME_TICK,
                Intent.ACTION_TIME_CHANGED,
                Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_BATTERY_CHANGED,
                Intent.ACTION_POWER_CONNECTED,
                Intent.ACTION_POWER_DISCONNECTED,
                WifiManager.WIFI_STATE_CHANGED_ACTION,
                WifiManager.NETWORK_STATE_CHANGED_ACTION,
                BluetoothDevice.ACTION_ACL_CONNECTED,
                BluetoothDevice.ACTION_ACL_DISCONNECTED,
                ConnectivityManager.CONNECTIVITY_ACTION -> {
                    HyperLog.i(TAG, "事件 $action，重新评估触发条件")
                    evaluateAll()
                }
            }
            if (!isInitialStickyBroadcast && action in systemIntentActions) {
                handleIntentTrigger(action)
            }
        }
    }

    private val nfcReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Protocol.ACTION_NFC_TAG) {
                handleNfcEvent(intent.getStringExtra(Protocol.EXTRA_NFC_TAG_ID))
            }
        }
    }

    private val systemFilter = IntentFilter().apply {
        addAction(Intent.ACTION_TIME_TICK)
        addAction(Intent.ACTION_TIME_CHANGED)
        addAction(Intent.ACTION_TIMEZONE_CHANGED)
        addAction(Intent.ACTION_BATTERY_CHANGED)
        addAction(Intent.ACTION_POWER_CONNECTED)
        addAction(Intent.ACTION_POWER_DISCONNECTED)
        addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
        addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
        addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
        addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        addAction(ConnectivityManager.CONNECTIVITY_ACTION)
        addAction(Intent.ACTION_SCREEN_ON)
        addAction(Intent.ACTION_SCREEN_OFF)
        addAction(Intent.ACTION_USER_PRESENT)
        addAction(Protocol.ACTION_ALARM_RINGING)
    }

    fun init() {
        if (observerRegistered) return

        registerReceiver(receiver, systemFilter)
        registerReceiver(nfcReceiver, IntentFilter(Protocol.ACTION_NFC_TAG), Protocol.PERMISSION_CONTROL)
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(AutomationStore.CONFIG_KEY),
            false,
            configObserver
        )
        observerRegistered = true
        refreshIntentActions()
        scope.launch {
            val triggerStates = mutableMapOf<String, AutomationTriggerState>()
            for (request in evaluationRequests) {
                evaluateAll(triggerStates)
            }
        }
        HyperLog.i(TAG, "SystemAutomationEngine 已初始化")
        evaluateAll()
    }

    private fun registerReceiver(receiver: BroadcastReceiver, filter: IntentFilter, permission: String? = null) {
        context.registerReceiver(receiver, filter, permission, mainHandler, Context.RECEIVER_EXPORTED)
        registeredReceivers.add(receiver)
    }

    private fun unregisterReceiver(receiver: BroadcastReceiver) {
        runCatching { context.unregisterReceiver(receiver) }.onSuccess {
            registeredReceivers.remove(receiver)
        }.onFailure {
            Log.w(TAG, "Failed to unregister automation receiver", it)
        }
    }

    /** 收集所有启用自动化中 TriggerIntent 块的广播 action。 */
    private fun collectIntentActions(): Set<String> {
        val automations = runCatching {
            AutomationStore.load(context).filter { it.enabled }
        }.getOrDefault(emptyList())
        val actions = mutableSetOf<String>()
        fun walk(blocks: List<AutomationBlock>) {
            for (block in blocks) {
                if (block.type is BlockType.TriggerIntent) {
                    block.stringParam("action").takeIf { it.isNotBlank() }?.let { actions.add(it) }
                }
                walk(block.children)
                walk(block.elseChildren)
            }
        }
        automations.forEach { walk(it.blocks) }
        return actions
    }

    /** 配置变化后重新收集意图 action 并更新接收器，保证新增/删除的意图触发立即生效。 */
    private fun refreshIntentActions() {
        val (systemActions, dynamicActions) = collectIntentActions()
            .filterNot { it == Protocol.ACTION_ALARM_RINGING || it == Protocol.ACTION_NFC_TAG }
            .partition(systemFilter::hasAction)
        systemIntentActions = systemActions.toSet()
        val newActions = dynamicActions.toSet()
        if (newActions == dynamicIntentActions) return

        val nextReceiver = if (newActions.isEmpty()) null else object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (this !== intentReceiver) return
                val action = intent.action ?: return
                handleIntentTrigger(action)
            }
        }
        if (nextReceiver != null) {
            try {
                registerReceiver(nextReceiver, IntentFilter().apply { newActions.forEach { addAction(it) } })
            } catch (e: RuntimeException) {
                Log.w(TAG, "Failed to refresh automation intent receiver", e)
                return
            }
        }

        val previousReceiver = intentReceiver
        intentReceiver = nextReceiver
        dynamicIntentActions = newActions
        previousReceiver?.let(::unregisterReceiver)
    }

    private fun handleIntentTrigger(action: String) {
        dispatchEvent(AutomationEvent.IntentReceived(action)) { hasIntentTrigger(it, action) }
    }

    /** 递归检查块树中是否存在匹配 action 的 TriggerIntent（与 collectIntentActions 一致）。 */
    private fun hasIntentTrigger(blocks: List<AutomationBlock>, action: String): Boolean {
        for (block in blocks) {
            if (block.type is BlockType.TriggerIntent && block.stringParam("action") == action) {
                return true
            }
            if (hasIntentTrigger(block.children, action)) return true
            if (hasIntentTrigger(block.elseChildren, action)) return true
        }
        return false
    }

    private fun handleScreenEvent(state: String) {
        dispatchEvent(AutomationEvent.Screen(state)) { hasScreenTrigger(it, state) }
    }

    /** 闹钟响铃事件。 */
    private fun handleAlarmEvent() {
        dispatchEvent(AutomationEvent.Alarm, ::hasAlarmTrigger)
    }

    /** NFC 标签事件。 */
    private fun handleNfcEvent(tagId: String?) {
        val scanned = tagId ?: ""
        dispatchEvent(AutomationEvent.Nfc(scanned)) { hasNfcTrigger(it, scanned) }
    }

    private fun dispatchEvent(event: AutomationEvent, matches: (List<AutomationBlock>) -> Boolean) {
        scope.launch {
            for (automation in AutomationStore.load(context)) {
                if (automation.enabled && matches(automation.blocks)) {
                    launch { execute(automation.blocks, event) }
                }
            }
        }
    }

    private fun hasScreenTrigger(blocks: List<AutomationBlock>, state: String): Boolean {
        for (block in blocks) {
            if (block.type is BlockType.TriggerScreen) {
                val expected = block.choiceParam("state", "解锁")
                val matches = when (expected) {
                    "锁定" -> state == "灭屏" || state == "锁定"
                    else -> state == expected
                }
                if (matches) return true
            }
            if (hasScreenTrigger(block.children, state)) return true
            if (hasScreenTrigger(block.elseChildren, state)) return true
        }
        return false
    }

    private fun hasAlarmTrigger(blocks: List<AutomationBlock>): Boolean {
        for (block in blocks) {
            if (block.type is BlockType.TriggerAlarm) return true
            if (hasAlarmTrigger(block.children)) return true
            if (hasAlarmTrigger(block.elseChildren)) return true
        }
        return false
    }

    private fun hasNfcTrigger(blocks: List<AutomationBlock>, tagId: String): Boolean {
        for (block in blocks) {
            if (block.type is BlockType.TriggerNfc) {
                val configured = block.stringParam("tagId").trim()
                if (configured.isBlank() || configured.equals(tagId, ignoreCase = true)) return true
            }
            if (hasNfcTrigger(block.children, tagId)) return true
            if (hasNfcTrigger(block.elseChildren, tagId)) return true
        }
        return false
    }

    fun shutdown() {
        evaluationRequests.cancel()
        scope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        if (observerRegistered) {
            observerRegistered = false
            runCatching { context.contentResolver.unregisterContentObserver(configObserver) }
        }
        intentReceiver = null
        registeredReceivers.toList().forEach(::unregisterReceiver)
        HyperLog.i(TAG, "SystemAutomationEngine 已关闭")
    }

    private fun evaluateAll() {
        evaluationRequests.trySend(Unit)
    }

    private suspend fun evaluateAll(triggerStates: MutableMap<String, AutomationTriggerState>) {
        val automations = AutomationStore.load(context).filter { automation ->
            automation.enabled && automation.blocks.any { it.isTriggerBlock() }
        }
        triggerStates.keys.retainAll(automations.mapTo(mutableSetOf()) { it.id })
        for (automation in automations) {
            val state = try {
                executor.evaluateTriggerState(automation.blocks)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to evaluate automation ${automation.id}", e)
                continue
            }
            val previous = triggerStates.put(automation.id, state)
            val changedConnections = state.changedConnections(previous)
            val triggered = state.matches && if (state.hasConnectionChangeTrigger) {
                changedConnections.isNotEmpty()
            } else {
                previous?.matches != true
            }
            if (triggered) {
                val event = if (changedConnections.isNotEmpty()) {
                    AutomationEvent.ConnectionChanged(changedConnections)
                } else null
                scope.launch { execute(automation.blocks, event) }
            }
        }
    }

    private suspend fun execute(blocks: List<AutomationBlock>, event: AutomationEvent?) {
        try {
            val result = executor.execute(blocks, event = event)
            HyperLog.i(TAG, "自动化执行结果：${result.success} ${result.message}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Automation execution failed", e)
        }
    }

    companion object {
        private const val TAG = "SystemAutomationEngine"
    }
}

/** 读取块字符串参数（system_server 触发引擎本地辅助，与 AutomationExecutor 一致）。 */
private fun AutomationBlock.stringParam(key: String, default: String = ""): String =
    parameters.find { it.key == key }
        ?.let { (it as? BlockParameter.StringParam)?.value }
        ?: default

/** 读取块 choice 参数（system_server 触发引擎本地辅助，与 AutomationExecutor 一致）。 */
private fun AutomationBlock.choiceParam(key: String, default: String = ""): String =
    parameters.find { it.key == key }
        ?.let { (it as? BlockParameter.ChoiceParam)?.value }
        ?: default
