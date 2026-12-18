package com.banana.hypermodes.systemserver.executor

import android.content.Context
import android.provider.Settings
import android.util.Log
import com.banana.hypermodes.data.SavedThirdPartyAction
import com.banana.hypermodes.thirdparty.ThirdPartyActionDispatch
import com.banana.hypermodes.utils.HyperLog
import com.banana.hypermodes.systemserver.StatusBarIconManager
import com.banana.hypermodes.systemserver.config.ModeConfig
import com.banana.hypermodes.systemserver.config.ModeType
import java.util.concurrent.Executors

/**
 * Executor for applying and reverting mode actions.
 *
 * This component orchestrates all mode controllers to apply complete mode configurations:
 * - DndController: Manages Do Not Disturb settings
 * - AppSuspendController: Suspends/unsuspends apps
 * - DisplayModeController: Applies dark mode and grayscale
 * - DeviceController: Manages device settings (silent mode, etc.)
 * - StatusBarIconManager: Shows/hides status bar icon
 * - WallpaperController: Applies/reverts lock-screen style + wallpaper set
 *
 * Features rollback on failure to ensure atomic mode application.
 *
 * @param context System context from system_server
 * @param classLoader System_server ClassLoader for reflection-based operations
 */
class ModeActionExecutor(
    private val context: Context,
    private val classLoader: ClassLoader
) {
    private val dndController = DndController(context)
    private val appSuspendController = AppSuspendController(context, classLoader)
    private val displayModeController = DisplayModeController(context)
    private val deviceController = DeviceController(context)
    private val statusBarIconManager = StatusBarIconManager(context, classLoader)
    private val wallpaperController = WallpaperController(context)

    // 模式动作里 setStream 等是阻塞 Binder 调用（内部最长 30s），必须脱离
    // system_server 主线程执行，避免 watchdog/ANR。
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "HyperModes-ModeExecutor").apply { isDaemon = true }
    }

    private var activeThirdPartyModeId: String? = null
    private val appliedThirdPartySettings = mutableMapOf<String, SavedThirdPartyAction>()
    private val executedThirdPartyCommands = mutableSetOf<String>()

    // Track what was applied for rollback
    private data class AppliedState(
        var deviceApplied: Boolean = false,
        var dndApplied: Boolean = false,
        var appsApplied: Boolean = false,
        var displayApplied: Boolean = false,
        var iconApplied: Boolean = false,
        var wallpaperApplied: Boolean = false
    )

    /**
     * Apply all actions configured in the mode.
     *
     * This method orchestrates all controllers to fully apply the mode configuration.
     * If any step fails, all previous steps are rolled back to maintain consistency.
     *
     * @param mode Mode configuration to apply
     * @throws Exception if mode application fails (after rollback)
     */
    /** 异步应用模式（脱离主线程）；失败在内部回滚并记录日志，不再向调用方抛出。 */
    fun applyMode(mode: ModeConfig) {
        executor.execute { applyModeInternal(mode) }
    }

    private fun applyModeInternal(mode: ModeConfig) {
        log("applyMode: ${mode.name} (id=${mode.id})")
        
        val applied = AppliedState()

        try {
            // Step 1: Apply device settings (includes silent mode)
            deviceController.apply(mode.device)
            applied.deviceApplied = true
            log("✓ Device settings applied")

            // Step 2: Apply DND settings (after silent mode)
            dndController.setDndLevel(mode.notification.dndLevel)
            applied.dndApplied = true
            log("✓ DND settings applied")

            // Step 3: Suspend apps
            if (mode.pausedApps.isNotEmpty()) {
                appSuspendController.suspendApps(mode.pausedApps)
                applied.appsApplied = true
                log("✓ ${mode.pausedApps.size} apps suspended")
            } else {
                log("No apps to suspend")
            }

            // Step 4: Apply display settings
            displayModeController.apply(mode.display)
            applied.displayApplied = true
            log("✓ Display settings applied")

            // Step 5: Update status bar icon
            statusBarIconManager.setIcon(mode.statusIcon, mode.name)
            applied.iconApplied = true
            log("✓ Status bar icon set")

            // Step 6: Apply wallpaper set (lock screen style + wallpaper)
            if (mode.wallpaper != null) {
                applied.wallpaperApplied = true
                wallpaperController.apply(mode.wallpaper)
                log("✓ Wallpaper set applied")
            } else {
                log("No wallpaper set to apply")
            }

            // Step 7: Apply third-party SDK actions. Failures are recorded per item
            // and never roll back the built-in mode settings.
            applyThirdPartyActions(mode)

            log("applyMode: completed successfully for ${mode.name}")

        } catch (e: Exception) {
            log("✗ Failed to apply mode ${mode.name}: ${e.message}")
            log("Rolling back partial changes...")
            
            // Rollback in reverse order
            try {
                if (applied.iconApplied) {
                    statusBarIconManager.removeIcon()
                    log("↩ Icon removed")
                }
                if (applied.wallpaperApplied) {
                    wallpaperController.restore()
                    log("↩ Wallpaper restored")
                }
                if (applied.displayApplied) {
                    displayModeController.restore()
                    log("↩ Display settings restored")
                }
                if (applied.appsApplied) {
                    appSuspendController.unsuspendApps()
                    log("↩ Apps unsuspended")
                }
                if (applied.dndApplied) {
                    dndController.restore()
                    log("↩ DND restored")
                }
                if (applied.deviceApplied) {
                    deviceController.restore()
                    log("↩ Device settings restored")
                }
                log("Rollback completed")
            } catch (rollbackException: Exception) {
                log("✗ Rollback failed: ${rollbackException.message}")
                // Log but don't throw - we're already handling an exception
            }

            logError("Failed to apply mode ${mode.name}", e)
        }
    }

    /**
     * Revert all actions that were applied by this mode.
     *
     * This method orchestrates all controllers to fully revert the mode configuration.
     * Errors during revert are logged but not thrown to allow cleanup to continue.
     *
     * @param mode Mode configuration to revert
     */
    /** 异步复原模式（脱离主线程）；错误记录日志，不向调用方抛出。 */
    fun revertMode(mode: ModeConfig) {
        executor.execute { revertModeInternal(mode) }
    }

    private fun revertModeInternal(mode: ModeConfig) {
        log("revertMode: ${mode.name} (id=${mode.id})")
        clearThirdPartyState()

        val errors = mutableListOf<String>()

        // Revert in reverse order of application
        // Continue even if steps fail to clean up as much as possible

        try {
            wallpaperController.restore()
            log("✓ Wallpaper restored")
        } catch (e: Exception) {
            val msg = "Failed to restore wallpaper: ${e.message}"
            log("✗ $msg")
            errors.add(msg)
        }

        try {
            statusBarIconManager.removeIcon()
            log("✓ Icon removed")
        } catch (e: Exception) {
            val msg = "Failed to remove icon: ${e.message}"
            log("✗ $msg")
            errors.add(msg)
        }

        try {
            displayModeController.restore()
            log("✓ Display settings restored")
        } catch (e: Exception) {
            val msg = "Failed to restore display: ${e.message}"
            log("✗ $msg")
            errors.add(msg)
        }

        try {
            appSuspendController.unsuspendApps()
            log("✓ Apps unsuspended")
        } catch (e: Exception) {
            val msg = "Failed to unsuspend apps: ${e.message}"
            log("✗ $msg")
            errors.add(msg)
        }

        try {
            deviceController.restore()
            log("✓ Device settings restored")
        } catch (e: Exception) {
            val msg = "Failed to restore device settings: ${e.message}"
            log("✗ $msg")
            errors.add(msg)
        }

        try {
            // Bedtime mode exits when the wake alarm is dismissed/turned off. The user expects
            // sleep mode and DND to turn off together. DND runs AFTER device restore so it wins
            // and clears both the interruption filter and MIUI silence_mode (勿扰).
            if (mode.type == ModeType.BEDTIME) {
                dndController.forceDisableAndClearOriginal()
            } else {
                dndController.restore()
            }
            log("✓ DND restored")
        } catch (e: Exception) {
            val msg = "Failed to restore DND: ${e.message}"
            log("✗ $msg")
            errors.add(msg)
        }

        if (errors.isEmpty()) {
            log("revertMode: completed successfully for ${mode.name}")
        } else {
            log("revertMode: completed with ${errors.size} error(s) for ${mode.name}")
            errors.forEach { log("  - $it") }
        }
    }

    private fun log(msg: String) {
        HyperLog.i(TAG, msg)
    }

    private fun logError(msg: String, t: Throwable? = null) {
        if (t != null) HyperLog.e(TAG, msg, t) else HyperLog.e(TAG, msg)
    }

    companion object {
        private const val TAG = "ModeActionExecutor"
        private const val THIRD_PARTY_COMMAND_STATE_KEY = "hypermodes_third_party_mode_state"
    }

    // ==================== Third-party SDK actions ====================

    private fun applyThirdPartyActions(mode: ModeConfig) {
        val actions = mode.appActions
        val newActivation = activeThirdPartyModeId != mode.id
        val restoredState = if (newActivation) readThirdPartyCommandState() else null
        if (newActivation) {
            activeThirdPartyModeId = mode.id
            appliedThirdPartySettings.clear()
            executedThirdPartyCommands.clear()
            val restored = restoredState?.first == mode.id
            if (restored) {
                // Restored the same active mode (process restart / boot): do not
                // re-run one-shot commands from this activation.
                executedThirdPartyCommands += restoredState?.second.orEmpty()
            }
            persistThirdPartyCommandState(mode.id, executedThirdPartyCommands)
            for (action in actions) {
                val key = action.stableKey()
                if (action.isCommand) {
                    if (restored) continue
                    executedThirdPartyCommands += key
                    persistThirdPartyCommandState(mode.id, executedThirdPartyCommands)
                    executeThirdPartyAction(action)
                } else {
                    appliedThirdPartySettings[key] = action
                    executeThirdPartyAction(action)
                }
            }
        } else {
            // Re-applying the active mode after an edit: only new or changed
            // setting actions run; commands wait for the next real activation.
            for (action in actions) {
                if (action.isCommand) continue
                val key = action.stableKey()
                if (appliedThirdPartySettings[key] != action) {
                    appliedThirdPartySettings[key] = action
                    executeThirdPartyAction(action)
                }
            }
        }
    }

    private fun executeThirdPartyAction(action: SavedThirdPartyAction) {
        try {
            val result = ThirdPartyActionDispatch.execute(context, action, "mode")
            val summary = when (result) {
                is com.banana.hypermodes.thirdparty.ThirdPartyExecutionResult.Receipt ->
                    "receipt=${result.receipt.status} field=${result.receipt.fieldId} request=${result.receipt.requestId}"
                is com.banana.hypermodes.thirdparty.ThirdPartyExecutionResult.NotExecuted ->
                    "not_executed=${result.reason} field=${result.fieldId}"
                is com.banana.hypermodes.thirdparty.ThirdPartyExecutionResult.Unknown ->
                    "result_unknown=${result.reason} request=${result.requestId}"
            }
            log("Third-party action ${action.packageName}/${action.actionId}: $summary")
        } catch (e: Exception) {
            log("Third-party action ${action.packageName}/${action.actionId} threw: ${e.message}")
        }
    }

    private fun clearThirdPartyState() {
        activeThirdPartyModeId = null
        appliedThirdPartySettings.clear()
        executedThirdPartyCommands.clear()
        try {
            Settings.Global.putString(context.contentResolver, THIRD_PARTY_COMMAND_STATE_KEY, null)
        } catch (_: Exception) {
        }
    }

    private fun readThirdPartyCommandState(): Pair<String, Set<String>>? {
        return try {
            val raw = Settings.Global.getString(context.contentResolver, THIRD_PARTY_COMMAND_STATE_KEY)
                ?: return null
            val lines = raw.split('\n')
            if (lines.size < 2 || lines[0] != "v1") null
            else lines[1] to lines.drop(2).filter { it.isNotEmpty() }.toSet()
        } catch (_: Exception) {
            null
        }
    }

    private fun persistThirdPartyCommandState(modeId: String, commands: Set<String>) {
        try {
            val raw = buildString {
                append("v1\n")
                append(modeId)
                for (key in commands.sorted()) {
                    append("\n")
                    append(key.replace('\n', ' '))
                }
            }
            Settings.Global.putString(context.contentResolver, THIRD_PARTY_COMMAND_STATE_KEY, raw)
        } catch (_: Exception) {
        }
    }

}
