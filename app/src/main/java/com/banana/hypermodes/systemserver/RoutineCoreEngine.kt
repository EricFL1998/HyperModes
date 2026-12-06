package com.banana.hypermodes.systemserver

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import com.banana.hypermodes.data.ModeConfigSettings
import com.banana.hypermodes.utils.HyperLog
import com.banana.hypermodes.systemserver.config.ModeConfig
import com.banana.hypermodes.systemserver.config.ModeType
import com.banana.hypermodes.systemserver.config.ConfigParser
import com.banana.hypermodes.systemserver.config.FullConfig
import com.banana.hypermodes.systemserver.executor.ModeActionExecutor
import com.banana.hypermodes.systemserver.trigger.BedtimeListener
import com.banana.hypermodes.systemserver.trigger.BedtimeReconciler
import com.banana.hypermodes.systemserver.trigger.TriggerGroupManager
import com.banana.hypermodes.systemserver.trigger.DrivingTriggerManager
import com.banana.hypermodes.systemserver.trigger.ScheduledModeManager

/**
 * Core engine running inside system_server.
 * This is a singleton that manages all mode logic without any app process.
 *
 * Key responsibilities:
 * - Watch Settings.Global["pixel_routines_full_config"] for config changes
 * - Parse and store mode configurations
 * - Activate/deactivate modes on demand
 * - Maintain current active mode state
 */
class RoutineCoreEngine private constructor() {

    enum class LifecycleState {
        RUNNING,
        REPLACING,
        REMOVED
    }

    private var systemContext: Context? = null
    private var classLoader: ClassLoader? = null

    private var currentActiveMode: ModeConfig? = null

    /** When currentActiveMode was (re)activated (ms); 0 when no mode is active.
     * BedtimeListener compares this against bedtime-state broadcast times to
     * ignore stale state that predates the activation. */
    private var currentModeActivatedAt: Long = 0L

    private var allModes: List<ModeConfig> = emptyList()

    @Volatile
    private var lifecycleState = LifecycleState.RUNNING

    private val lifecycleLock = Any()
    private val modeLock = Any()  // Protects currentActiveMode and currentModeActivatedAt

    
    /**
     * Get current active mode safely.
     * Must be called with modeLock held, or use this safe accessor.
     */
    private fun getCurrentActiveModeSync(): ModeConfig? {
        return synchronized(modeLock) { currentActiveMode }
    }
    
    /**
     * Set current active mode safely.
     */
    private fun setCurrentActiveModeSync(mode: ModeConfig?, activatedAt: Long = System.currentTimeMillis()) {
        synchronized(modeLock) {
            currentActiveMode = mode
            currentModeActivatedAt = if (mode != null) activatedAt else 0L
        }
    }

    // Track manually dismissed scheduled modes: modeId -> dismiss timestamp
    // When user manually closes a mode during its scheduled period,
    // it won't auto-reopen until the next scheduled period starts
    private val dismissedScheduledModes = mutableMapOf<String, Long>()

    private var drivingTriggerManager: DrivingTriggerManager? = null
    private var scheduledModeManager: ScheduledModeManager? = null
    private var triggerGroupManager: TriggerGroupManager? = null
    private var bedtimeListener: BedtimeListener? = null
    private var modeActionExecutor: ModeActionExecutor? = null

    private var mainHandler: Handler? = null
    private var configObserverOwner: EngineObserverOwner? = null

    /**
     * Initialize the engine in system_server context.
     * Must be called from AMS.systemReady() or similar system_server initialization point.
     *
     * @param context System context (from system_server)
     * @param loader System_server ClassLoader for reflection
     */
    fun init(context: Context, loader: ClassLoader) {
        if (lifecycleState == LifecycleState.REMOVED) {
            // Check if it was reinstalled
            if (isPackageInstalled(context, com.banana.hypermodes.protocol.Protocol.MODULE_PACKAGE)) {
                log("Engine was REMOVED but package is present, resetting state to RUNNING")
                lifecycleState = LifecycleState.RUNNING
            } else {
                log("Engine is REMOVED and package missing, skipping init")
                return
            }
        } else if (!isPackageInstalled(context, com.banana.hypermodes.protocol.Protocol.MODULE_PACKAGE)) {
            log("Engine is RUNNING but package missing on boot, triggering shutdown")
            // Initialize mainHandler first so shutdown can post to it
            systemContext = context
            mainHandler = Handler(Looper.getMainLooper())
            shutdownForPackageRemoval()
            return
        }
        log("Initializing RoutineCoreEngine...")
        systemContext = context
        classLoader = loader
        mainHandler = Handler(Looper.getMainLooper())

        // Initialize components
        modeActionExecutor = ModeActionExecutor(context, loader)
        drivingTriggerManager = DrivingTriggerManager(context, this)
        scheduledModeManager = ScheduledModeManager(context, this)
        triggerGroupManager = TriggerGroupManager(context, this)
        bedtimeListener = BedtimeListener(context, this).also {
            it.registerStateSources()
        }

        // Watch for config changes in Settings.Global
        observeConfigChanges(context)

        // Quick restore: show icon immediately if there's an active mode
        restoreActiveIcon(context)

        // Load full config asynchronously to avoid blocking systemReady
        mainHandler?.post {
            loadConfigFromSettings()
            log("RoutineCoreEngine initialized successfully")
        }
    }

    /**
     * Quickly restore the status bar icon if a mode was active before reboot.
     * This runs synchronously to show the icon as soon as possible.
     */
    private fun restoreActiveIcon(context: Context) {
        try {
            // Parse config to find the active mode's icon
            val json = ModeConfigSettings.read(context)
            if (json.isNullOrBlank()) return

            val config = ConfigParser.parseConfig(json)
            val activeModeId = config.activeModeId
            if (activeModeId.isNullOrBlank()) return

            val activeMode = config.modes.find { it.id == activeModeId } ?: return

            // Show icon immediately
            modeActionExecutor?.run {
                val iconManager = javaClass.getDeclaredField("statusBarIconManager").apply {
                    isAccessible = true
                }[this] as? StatusBarIconManager

                // Use statusIcon if available, fallback to icon mapping
                val statusIcon = activeMode.statusIcon
                    ?: com.banana.hypermodes.data.ModeIconMapper.getStatusBarIcon(activeMode.icon)

                iconManager?.setIcon(statusIcon, activeMode.name)
                log("Quick restored icon for mode: ${activeMode.name} (icon=$statusIcon)")
            }
        } catch (e: Exception) {
            log("Failed to quick restore icon: ${e.message}")
        }
    }

    private fun observeConfigChanges(context: Context) {
        val handler = mainHandler ?: Handler(Looper.getMainLooper())
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                if (lifecycleState == LifecycleState.REMOVED) return
                log("Config changed, reloading...")
                loadConfigFromSettings()
            }
        }

        val owner = EngineObserverOwner(
            registerAction = { registeredObserver ->
                context.contentResolver.registerContentObserver(
                    Settings.Global.getUriFor(CONFIG_KEY),
                    false,
                    registeredObserver
                )
            },
            unregisterAction = { registeredObserver ->
                context.contentResolver.unregisterContentObserver(registeredObserver)
            }
        )
        owner.register(observer)
        configObserverOwner = owner
        log("ContentObserver registered for $CONFIG_KEY")
    }

    /**
     * Load configuration from Settings.Global and update internal state.
     * Called on initialization and whenever config changes.
     */
    private fun loadConfigFromSettings() {
        Log.e("RoutineCoreEngine", "============ loadConfigFromSettings() CALLED ============")
        val context = systemContext ?: return
        if (lifecycleState == LifecycleState.REMOVED) return

        if (!isPackageInstalled(context, com.banana.hypermodes.protocol.Protocol.MODULE_PACKAGE)) {
            if (PackagePresencePolicy.onMissingPackage(lifecycleState) == PackagePresencePolicy.MissingPackageAction.SHUTDOWN) {
                log("Package uninstalled but setting exists, triggering shutdown")
                shutdownForPackageRemoval()
            }
            return
        }

        try {
            val json = ModeConfigSettings.read(context)
            if (json.isNullOrBlank()) {
                log("No config found in Settings.Global[$CONFIG_KEY] - treating as empty")
                // treat as empty config: cancel schedules and revert current mode
                scheduledModeManager?.updateSchedules(emptyList(), allowActivation = false)
                drivingTriggerManager?.init(emptyList())
                triggerGroupManager?.updateModes(emptyList())
                currentActiveMode?.let {
                    log("Reverting active mode due to missing config: ${it.name}")
                    modeActionExecutor?.revertMode(it)
                    currentActiveMode = null
                    currentModeActivatedAt = 0L
                }
                allModes = emptyList()
                return
            }

            val parsedConfig = ConfigParser.parseConfig(json)
            val migratedConfig = com.banana.hypermodes.data.ModeStore.migrateOrSeedCinema(parsedConfig)
            val config = if (migratedConfig != parsedConfig) {
                val migratedJson = ConfigParser.serializeConfig(migratedConfig)
                val committed = ModeConfigSettings.compareAndSet(context, json, migratedJson)
                if (committed == com.banana.hypermodes.data.ModeConfigWriteResult.WRITTEN) {
                    log("Migrated cinema mode to fixed id 'cinema' in system_server")
                    return
                }
                parsedConfig
            } else {
                parsedConfig
            }
            allModes = config.modes
            log("Config loaded: ${allModes.size} modes")

            // Load persisted dismissal records
            dismissedScheduledModes.clear()
            dismissedScheduledModes.putAll(config.dismissedModes)
            if (dismissedScheduledModes.isNotEmpty()) {
                log("Loaded ${dismissedScheduledModes.size} dismissal records from config")
            }

            // Update schedulers with new mode list
            scheduledModeManager?.updateSchedules(config.modes, allowActivation = true)

            // Update driving trigger manager with new mode list
            drivingTriggerManager?.init(config.modes)

            // Update complex trigger manager
            triggerGroupManager?.init(config.modes)

            // The manager syncs above may have RE-ENTRANTLY activated a mode:
            // a trigger (or schedule) that is already active fires during
            // init and activateMode() writes the new activeModeId to
            // Settings.Global. The `config` parsed at entry is then stale, and
            // reconciling against it below would instantly tear the mode back
            // down and record a bogus manual dismiss. Bail out instead — the
            // activation's observer echo reloads us with a fresh parse.
            val latestJson = ModeConfigSettings.read(context)
            if (latestJson != json) {
                log("Config changed during manager sync (trigger fired) - deferring to reload")
                return
            }

            // Handle active mode changes before synchronizing external trigger state.
            if (config.activeModeId != null) {
                if (currentActiveMode?.id != config.activeModeId) {
                    // Deactivate current mode if it's different from the new one
                    currentActiveMode?.let { oldMode ->
                        log("Deactivating current mode before switch: ${oldMode.name}")
                        modeActionExecutor?.revertMode(oldMode)
                    }

                    // Restore or switch to the specified active mode
                    val mode = allModes.find { it.id == config.activeModeId }
                    if (mode != null) {
                        log("Activating mode from config: ${mode.name}")
                        currentActiveMode = mode
                        currentModeActivatedAt = System.currentTimeMillis()
                        clearDismissRecord(mode.id)
                        modeActionExecutor?.applyMode(mode)
                        // Manual UI activation comes through THIS config path, not
                        // activateMode() — route DeskClock sync through the reconciler.
                        if (mode.type == ModeType.BEDTIME) {
                            executeBedtimeDecisions(BedtimeReconciler.decide(
                                BedtimeReconciler.Event.ModeActivatedViaConfig(
                                    System.currentTimeMillis()
                                ),
                                bedtimeSnapshot()
                            ))
                        }
                    } else {
                        log("Active mode not found in config: ${config.activeModeId}")
                        currentActiveMode = null
                        currentModeActivatedAt = 0L
                    }
                } else {
                    log("Active mode unchanged: ${currentActiveMode?.name}")
                    // Even though the mode ID is unchanged, the mode's settings may have
                    // changed (e.g., user toggled DND in driving mode). Reapply the mode
                    // with the new configuration to ensure settings take effect immediately.
                    val updatedMode = allModes.find { it.id == config.activeModeId }
                    if (updatedMode != null) {
                        currentActiveMode = updatedMode
                        modeActionExecutor?.applyMode(updatedMode)
                    }
                }
            } else {
                // activeModeId is null: deactivate current mode if one is active
                currentActiveMode?.let { activeMode ->
                    // When the user manually turns off a scheduled mode from the UI,
                    // ModeControlBridge writes activeModeId=null directly to
                    // Settings.Global, so RoutineCoreEngine.deactivateMode() is not
                    // invoked and no dismiss record is created. Record it here so
                    // the scheduler won't reactivate this mode later in the same
                    // period (e.g. when the user creates or deletes another mode).
                    if ((activeMode.type == ModeType.SCHEDULED) || (activeMode.type == ModeType.BEDTIME)) {
                        val now = System.currentTimeMillis()
                        dismissedScheduledModes[activeMode.id] = now
                        log("Recorded manual dismiss for mode ${activeMode.id} at timestamp $now (from config change)")

                        commitConfig { latest ->
                            if (latest.activeModeId != null || latest.modes.none { it.id == activeMode.id }) {
                                return@commitConfig null
                            }
                            val existing = latest.dismissedModes[activeMode.id] ?: 0L
                            latest.copy(dismissedModes = latest.dismissedModes + (activeMode.id to maxOf(now, existing)))
                        }

                        // Manual bedtime dismiss via Settings.Global: command routing
                        // decided by the reconciler (skip-once in-window, exit outside).
                        if (activeMode.type == ModeType.BEDTIME) {
                            executeBedtimeDecisions(BedtimeReconciler.decide(
                                BedtimeReconciler.Event.ModeDeactivatedViaConfig(
                                    System.currentTimeMillis(),
                                    isInBedtimeWindow(activeMode)
                                ),
                                bedtimeSnapshot()
                            ))
                        }
                    }
                    log("Deactivating current mode: ${activeMode.name}")
                    modeActionExecutor?.revertMode(activeMode)
                    currentActiveMode = null
                    currentModeActivatedAt = 0L
                }
            }

            // Notify UI that state or config has changed
            broadcastModeState(config.activeModeId)
        } catch (e: Exception) {
            log("Failed to load config: ${e.message}")
            e.printStackTrace()
        }
    }

    /**
     * Activate a mode by ID.
     * Deactivates current mode first if one is active.
     * Updates Settings.Global to persist active mode.
     * Reschedules alarms after activation.
     *
     * @param modeId Mode identifier to activate
     */
    fun activateMode(modeId: String) {
        if (lifecycleState == LifecycleState.REMOVED) {
            log("Cannot activate mode: engine is REMOVED")
            return
        }
        if (currentActiveMode?.id == modeId) {
            log("Mode already active: $modeId")
            return
        }
        var selectedMode: ModeConfig? = null
        if (!commitConfig { config ->
                selectedMode = config.modes.find { it.id == modeId } ?: return@commitConfig null
                config.copy(
                    activeModeId = modeId,
                    lastModeId = modeId,
                    dismissedModes = config.dismissedModes - modeId
                )
            }
        ) {
            log("Cannot activate mode: config commit rejected for $modeId")
            return
        }
        val mode = selectedMode ?: return
        dismissedScheduledModes.remove(modeId)

        log("Activating mode: ${mode.name} (id=$modeId)")

        // Deactivate current mode first
        currentActiveMode?.let {
            log("Deactivating current mode: ${it.name}")
            modeActionExecutor?.revertMode(it)
        }

        // Apply new mode
        currentActiveMode = mode
        currentModeActivatedAt = System.currentTimeMillis()
        modeActionExecutor?.applyMode(mode)

        broadcastModeState(modeId)

        // Reschedule alarms (next occurrence after activation)
        scheduledModeManager?.updateSchedules(allModes, allowActivation = false)

        log("Mode activated successfully: ${mode.name}")
    }

    /**
     * Deactivate a mode by ID.
     * Reverts mode actions and clears active mode from Settings.Global.
     * Records dismiss timestamp for scheduled modes if manually dismissed.
     * Reschedules alarms after deactivation.
     *
     * @param modeId Mode identifier to deactivate
     * @param isManualDismiss true if user manually closed, false if automatic (e.g., end alarm)
     */
    fun deactivateMode(modeId: String, isManualDismiss: Boolean = true) {
        if (lifecycleState == LifecycleState.REMOVED) {
            log("Cannot deactivate mode: engine is REMOVED")
            return
        }
        val mode = currentActiveMode
        if (mode == null || mode.id != modeId) {
            log("Cannot deactivate mode: mode not active: $modeId")
            return
        }

        log("Deactivating mode: ${mode.name} (id=$modeId, manual=$isManualDismiss)")

        if (!isManualDismiss) {
            // Automatic deactivation. Check if any other trigger still wants this mode active.
            if (isAnyTriggerActive(modeId)) {
                log("Deactivation skipped for $modeId: other triggers are still active")
                // The end alarm that brought us here was one-shot; re-arm it
                // (and everything else) for the next occurrence.
                scheduledModeManager?.updateSchedules(allModes, allowActivation = false)
                return
            }
        }

        val dismissedAt = if (isManualDismiss && (mode.type == ModeType.SCHEDULED || mode.type == ModeType.BEDTIME)) {
            System.currentTimeMillis()
        } else {
            null
        }
        if (!commitConfig { config ->
                if (config.activeModeId != modeId) return@commitConfig null
                val dismissals = if (dismissedAt == null) config.dismissedModes
                    else config.dismissedModes + (modeId to dismissedAt)
                config.copy(activeModeId = null, dismissedModes = dismissals)
            }
        ) {
            log("Cannot deactivate mode: config commit rejected for $modeId")
            return
        }

        modeActionExecutor?.revertMode(mode)

        currentActiveMode = null
        currentModeActivatedAt = 0L

        if (dismissedAt != null) {
            dismissedScheduledModes[modeId] = dismissedAt
            log("Recorded manual dismiss for mode $modeId at timestamp $dismissedAt")
        }

        broadcastModeState(null)

        // Reschedule alarms (next occurrence after deactivation)
        scheduledModeManager?.updateSchedules(allModes, allowActivation = false)

        log("Mode deactivated successfully: ${mode.name}")
    }

    private fun commitConfig(transform: (FullConfig) -> FullConfig?): Boolean {
        val context = systemContext ?: return false
        return try {
            ModeConfigSettings.updateConfig(context, transform)
        } catch (e: Exception) {
            log("Failed to commit mode config: ${e.message}")
            false
        }
    }

    private fun broadcastModeState(modeId: String?) {
        val context = systemContext ?: return
        try {
            // No package restriction: the mode-display coordinator runs in the
            // SystemUI process and must receive this too.
            val intent = Intent(com.banana.hypermodes.protocol.Protocol.ACTION_MODE_STATE).apply {
                if (modeId != null) {
                    putExtra(com.banana.hypermodes.protocol.Protocol.EXTRA_MODE_ID, modeId)
                }
            }
            context.sendBroadcast(intent)
            log("Broadcast mode state: ${modeId ?: "null"}")
        } catch (e: Exception) {
            log("Failed to broadcast mode state: ${e.message}")
            e.printStackTrace()
        }
    }

    /**
     * True if now falls inside the bedtime mode's configured sleep window
     * ([startTime, endTime), overnight windows supported, repeatDays respected;
     * 1 = Monday .. 7 = Sunday). Unknown/unparseable schedule defaults to true,
     * preserving the legacy in-schedule behavior.
     */
    private fun isInBedtimeWindow(mode: ModeConfig): Boolean {
        val start = mode.startTime ?: return true
        val end = mode.endTime ?: return true
        return try {
            val startT = java.time.LocalTime.parse(start)
            val endT = java.time.LocalTime.parse(end)
            if (startT == endT) return true
            val now = java.time.LocalTime.now()
            val today = java.time.LocalDate.now()
            val repeat = mode.repeatDays
            fun isRepeatDay(date: java.time.LocalDate) =
                repeat == null || repeat.contains(date.dayOfWeek.value)
            if (startT < endT) {
                isRepeatDay(today) && !now.isBefore(startT) && now.isBefore(endT)
            } else {
                // Overnight window (e.g. 23:00 -> 07:00): after midnight the
                // period belongs to yesterday's schedule day.
                (!now.isBefore(startT) && isRepeatDay(today)) ||
                        (now.isBefore(endT) && isRepeatDay(today.minusDays(1)))
            }
        } catch (e: Exception) {
            log("isInBedtimeWindow parse failed ($start-$end): ${e.message}")
            true
        }
    }

    private fun sendBedtimeCommand(action: String) {
        val context = systemContext ?: return
        try {
            context.sendBroadcast(Intent(action).apply {
                setPackage(com.banana.hypermodes.protocol.Protocol.TARGET_PACKAGE)
            })
            log("Sent command to DeskClock: $action")
        } catch (e: Exception) {
            log("Failed to send command to DeskClock: ${e.message}")
        }
    }

    /**
     * Single entry point for DeskClock bedtime-state signals (via BedtimeListener).
     * All policy lives in BedtimeReconciler; this only builds the snapshot and
     * executes the resulting decisions.
     */
    fun onBedtimeSignal(active: Boolean, reasonName: String?, eventTime: Long = 0L) {
        if (lifecycleState == LifecycleState.REMOVED) return
        val reason = BedtimeReconciler.Reason.fromString(reasonName, active)
        // 优先用 DeskClock 侧的事件时间（单设备共享时钟），避免广播投递延迟导致
        // 反抖 guard 用"接收时间"判不出 stale 信号；缺失或异常(未来过大)时回退接收时间。
        val now = System.currentTimeMillis()
        val stamp = if (eventTime in 1..now + 60_000) eventTime else now
        val decisions = BedtimeReconciler.decide(
            BedtimeReconciler.Event.DeskClockSignal(active, reason, stamp),
            bedtimeSnapshot()
        )
        log("Bedtime signal active=$active reason=$reason -> ${decisions.joinToString()}")
        executeBedtimeDecisions(decisions)
    }

    private fun bedtimeSnapshot(): BedtimeReconciler.Snapshot {
        val bedtime = allModes.firstOrNull { it.type == ModeType.BEDTIME }
        return BedtimeReconciler.Snapshot(
            bedtimeModeExists = bedtime != null,
            modeActive = currentActiveMode?.type == ModeType.BEDTIME,
            modeActivatedAt = currentModeActivatedAt,
            dismissedAt = bedtime?.let { dismissedScheduledModes[it.id] }
        )
    }

    private fun executeBedtimeDecisions(decisions: List<BedtimeReconciler.Decision>) {
        if (decisions.isEmpty()) return
        val bedtime = allModes.firstOrNull { it.type == ModeType.BEDTIME } ?: return
        for (d in decisions) when (d) {
            BedtimeReconciler.Decision.ActivateMode -> activateMode(bedtime.id)
            is BedtimeReconciler.Decision.DeactivateMode ->
                deactivateMode(bedtime.id, isManualDismiss = d.recordDismiss)
            is BedtimeReconciler.Decision.SendDeskClockCommand -> sendBedtimeCommand(
                when (d.command) {
                    BedtimeReconciler.Command.START_BEDTIME ->
                        com.banana.hypermodes.protocol.Protocol.ACTION_START_BEDTIME
                    BedtimeReconciler.Command.SKIP_WAKE_ALARM_ONCE ->
                        com.banana.hypermodes.protocol.Protocol.ACTION_SKIP_WAKE_ALARM_ONCE
                    BedtimeReconciler.Command.EXIT_BEDTIME ->
                        com.banana.hypermodes.protocol.Protocol.ACTION_EXIT_BEDTIME
                    BedtimeReconciler.Command.ENABLE_WAKE_ALARM ->
                        com.banana.hypermodes.protocol.Protocol.ACTION_ENABLE_WAKE_ALARM
                }
            )
        }
    }

    /**
     * Get the currently active mode, or null if no mode is active.
     */
    fun getCurrentActiveMode(): ModeConfig? = currentActiveMode

    /** When the current mode was activated (ms); 0 when no mode is active. */
    fun getCurrentModeActivatedAt(): Long = currentModeActivatedAt

    private fun isAnyTriggerActive(modeId: String): Boolean {
        val mode = allModes.find { it.id == modeId } ?: return false

        // Check Time schedule
        if (scheduledModeManager?.isModeActive(mode) == true) return true

        // Check Complex triggers
        if (triggerGroupManager?.isModeActiveByTrigger(modeId) == true) return true

        // Driving (legacy DYNAMIC_TRIGGER) is currently handled by DrivingTriggerManager.
        // It calls deactivateMode directly, so we don't necessarily need to check it here
        // if we assume it only manages its own mode.

        return false
    }

    /**
     * Check if a mode was manually dismissed during the current scheduled period.
     * Used by scheduler to prevent re-activation after manual dismissal.
     *
     * @param modeId Mode identifier
     * @param periodStartTime Start time of the current scheduled period (milliseconds)
     * @return true if mode was dismissed after the period started
     */
    fun isDismissedInCurrentPeriod(modeId: String, periodStartTime: Long): Boolean {
        val dismissTime = dismissedScheduledModes[modeId] ?: return false

        // If dismiss happened after this period started, it's dismissed for this period
        val isDismissed = dismissTime >= periodStartTime

        // Clean up old dismiss records (older than 24 hours)
        if (System.currentTimeMillis() - dismissTime > 24 * 60 * 60 * 1000) {
            clearDismissRecord(modeId)
            return false
        }

        return isDismissed
    }

    /**
     * Clear dismiss record when a new scheduled period starts.
     * Called by ScheduledModeManager when the mode is activated by schedule.
     */
    fun clearDismissRecord(modeId: String) {
        val dismissedAt = dismissedScheduledModes.remove(modeId) ?: return
        log("Cleared dismiss record for mode $modeId (new period started)")
        commitConfig { config ->
            if (config.dismissedModes[modeId] == dismissedAt) {
                config.copy(dismissedModes = config.dismissedModes - modeId)
            } else {
                config
            }
        }
    }

    /** 时间触发器的窗口开/关变化，交给 TriggerGroupManager 重算整组（含复合组的 AND）。 */
    fun onTimeTriggerFired(modeId: String) {
        triggerGroupManager?.recheck(modeId)
    }

    private fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Atomically closes the lifecycle gate before cleanup work or queued callbacks can run.
     * REMOVED is terminal for the current system_server process.
     */
    fun beginPackageRemoval(): Boolean = synchronized(lifecycleLock) {
        if (lifecycleState == LifecycleState.REMOVED) return false
        log("Engine lifecycle transition: $lifecycleState -> REMOVED")
        lifecycleState = LifecycleState.REMOVED
        true
    }

    /**
     * Set the lifecycle state of the engine.
     */
    fun setLifecycleState(state: LifecycleState) {
        synchronized(lifecycleLock) {
            if (lifecycleState == LifecycleState.REMOVED) {
                log("Engine is already REMOVED, ignoring transition to $state")
                return
            }
            log("Engine lifecycle transition: $lifecycleState -> $state")
            lifecycleState = state
        }
        if (state == LifecycleState.RUNNING) {
            mainHandler?.post { loadConfigFromSettings() }
        }
    }

    /**
     * Get the current lifecycle state.
     */
    fun getLifecycleState(): LifecycleState = lifecycleState

    /**
     * Idempotent shutdown for package removal.
     * Clears all runtime state and reverts system changes.
     */
    fun shutdownForPackageRemoval() {
        if (!beginPackageRemoval()) {
            log("Engine already removed, skipping shutdown")
            return
        }

        val cleanup = {
            log("Starting engine shutdown for package removal...")
            performPackageRemovalCleanup()
        }

        mainHandler?.post(cleanup) ?: cleanup()
    }

    private fun performPackageRemovalCleanup() {
        // 1. Cancel all alarms
        scheduledModeManager?.cancelAllSchedules()

        // 2. Unregister engine configuration observer
        try {
            configObserverOwner?.release()
        } catch (e: Exception) {
            log("Failed to unregister config observer: ${e.message}")
        }
        configObserverOwner = null

        // 3. Unregister triggers and listeners without normal deactivation side effects
        drivingTriggerManager?.cleanupForPackageRemoval()
        triggerGroupManager?.release()
        bedtimeListener?.cleanupForPackageRemoval()

        // 4. Revert active mode
        currentActiveMode?.let {
            log("Reverting active mode for shutdown: ${it.name}")
            modeActionExecutor?.revertMode(it)
            currentActiveMode = null
            currentModeActivatedAt = 0L
        }

        // 4. Send DeskClock disable command while the injected bridge may still be alive
        sendBedtimeCommand(com.banana.hypermodes.protocol.Protocol.ACTION_DISABLE_BEDTIME)

        // 5. Clear state
        allModes = emptyList()
        dismissedScheduledModes.clear()

        // 6. Remove global config
        val context = systemContext
        if (context != null) {
            try {
                if (ModeConfigSettings.clear(context)) {
                    log("Removed global config from Settings.Global")
                } else {
                    log("Global config removal was not committed")
                }
            } catch (e: Exception) {
                log("Failed to remove global config: ${e.message}")
            }
        }

        log("RoutineCoreEngine shutdown complete")
    }

    private fun log(msg: String) {
        HyperLog.i(TAG, msg)
    }

    companion object {
        private const val TAG = "RoutineCoreEngine"
        private const val CONFIG_KEY = ModeConfigSettings.KEY

        @Volatile
        private var instance: RoutineCoreEngine? = null

        /**
         * Get the singleton instance of RoutineCoreEngine.
         * Thread-safe double-checked locking pattern.
         */
        fun getInstance(): RoutineCoreEngine {
            return instance ?: synchronized(this) {
                instance ?: RoutineCoreEngine().also { instance = it }
            }
        }
    }
}
