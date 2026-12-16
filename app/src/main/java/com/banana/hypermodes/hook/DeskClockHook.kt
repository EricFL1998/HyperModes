package com.banana.hypermodes.hook

import android.app.Application
import android.app.Activity
import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.UserManager
import android.util.Log
import com.banana.hypermodes.protocol.PackageLifecyclePolicy
import com.banana.hypermodes.protocol.Protocol
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule

/**
 * Hooks Application.attach(Context) inside DeskClock — the same capture point
 * the reference module (HyperCeiler) uses: attach is final, always called,
 * and after chain.proceed() the Application's base context is ready.
 * Registers the command receiver, then delegates to BedtimeController.
 *
 * The exported receiver requires the signature-level sender permission.
 * Android's system UID can also dispatch the engine's bedtime commands.
 */
class DeskClockHook(private val module: XposedModule) {

    /**
     * 睡眠模式的结束条件：只有"本次起床闹钟被关闭"（响铃界面关闭/通知操作/
     * 自动超时关闭/取消贪睡）或用户显式操作（永久关闭起床闹钟、跳过一次、
     * 手动关闭模式）才退出。响铃与贪睡只是同一次闹钟会话的延续，不结束睡眠。
     *
     * Set synchronously around AlarmHelper.setZenMode while a wake-alarm session
     * is live: setZenMode's time-window exit branch (fired by miui ALARM_CHANGED
     * after every ring/snooze re-arm, by doInWakeTime, by boot/time changes) must
     * not end bedtime — but its next-night ACTION_ENTER_ZENMODE scheduling must
     * still run, so only the nested exitZenMode is suppressed, never the call.
     */
    private val suppressSetZenModeExit = ThreadLocal.withInitial { false }

    /**
     * Set when a nested ZenModeUtil.enterZenMode/exitZenMode hook already
     * handled (or suppressed) the state transition inside AlarmHelper.setZenMode,
     * so the outer hook skips emitting a duplicate or conflicting signal.
     */
    private val zenTransitionHandled = ThreadLocal.withInitial { false }

    /**
     * True synchronously inside AlarmService.handleAlarm for the wake alarm.
     * handleAlarm auto-disables a non-repeating wake alarm when it FIRES
     * (AlarmHelper.enableAlarm(MIN_VALUE, false)) — that nested call must not
     * be mistaken for the user disabling the wake alarm in settings.
     */
    private val inWakeAlarmRingChain = ThreadLocal.withInitial { false }

    /**
     * The wake alarm has fired and not been dismissed yet (ringing or snoozed).
     * In-memory only; a pending snooze is additionally persisted by DeskClock
     * (AlarmClock/snooze_ids) and checked via isWakeAlarmSnoozePending, so the
     * session survives a DeskClock process restart. Cleared whenever a real
     * (unsuppressed) ZenModeUtil.exitZenMode runs.
     */
    @Volatile
    private var wakeAlarmSessionActive = false

    /** True while bedtime was started by an external Android AutomaticZenRule. */
    @Volatile
    private var externalBedtimeActive = false

    fun install(classLoader: ClassLoader) {
        val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
        module.hook(attach)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(object : XposedInterface.Hooker {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val result = chain.proceed()
                    val getThisObjectMethod = (chain as Any).javaClass.getMethod("getThisObject")
                    val app = getThisObjectMethod.invoke(chain) as Application
                    try {
                        registerReceiver(app, classLoader)
                        registerPackageLifecycleReceiver(app, classLoader)
                    } catch (t: Throwable) {
                        log("receiver registration failed: $t")
                    }
                    return result
                }
            })
        hookBedtimeStateSignals(classLoader)
        hookWakeAlarmDismissal(classLoader)
        hookWakeAlarmSnoozeCancel(classLoader)
        hookAlarmSkip(classLoader)
        hookAlarmEnable(classLoader)
        hookAlarmRinging(classLoader)
        hookWakeAlarmRingSession(classLoader)
    }

    /**
     * Official HyperOS behavior ends bedtime AT the scheduled wake time
     * (BedtimeUtil.doInWakeTime -> AlarmHelper.setZenMode -> exitZenMode),
     * before the user even touches the ringing alarm. We change the end
     * condition to the official alarm-dismiss gesture instead:
     *
     *  - doInWakeTime: hold the exit synchronously when the wake alarm is
     *    enabled (fallback layer for the session-based hold in
     *    hookAlarmHelperSetZenMode, in case the AlarmService.handleAlarm
     *    signature ever changes). The official implementation runs completely,
     *    preserving setSleepNotification and next-night ACTION_ENTER_ZENMODE
     *    scheduling. (No wake alarm enabled -> proceed without suppression,
     *    otherwise bedtime would have no end trigger at all.)
     *  - AlarmHelper.dismissAlarm: the funnel every dismiss path
     *    (alert UI button, notification action, auto-dismiss timeout) goes
     *    through. The wake alarm's id is Integer.MIN_VALUE (see
     *    BedtimeUtil.queryWakeAlarm / AlarmReceiver.registerWakeAlarm). When
     *    it is dismissed, call ZenModeUtil.exitZenMode — our
     *    hookBedtimeStateSignals then pushes bedtime-inactive to the app.
     *    Snoozing does NOT call dismissAlarm, so snooze keeps bedtime on.
     */
    private fun hookWakeAlarmDismissal(classLoader: ClassLoader) {
        // 1) Delay the scheduled wake-time exit until the alarm is dismissed.
        try {
            val bedtimeUtil = classLoader.loadClass(CLS_BEDTIME_UTIL)
            val doInWakeTime = bedtimeUtil.getDeclaredMethod("doInWakeTime", Context::class.java)
            module.hook(doInWakeTime)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val context = chain.getArg(0) as? Context ?: return chain.proceed()
                        if (!isWakeAlarmEnabled(context, classLoader)) return chain.proceed()
                        suppressSetZenModeExit.set(true)
                        try {
                            val result = chain.proceed()
                            log("wake time reached: bedtime kept on until alarm dismiss")
                            return result
                        } finally {
                            suppressSetZenModeExit.set(false)
                        }
                    }
                })
            log("BedtimeUtil.doInWakeTime hooked")
        } catch (t: Throwable) {
            log("doInWakeTime not found: ${t.message}")
        }

        // 2) End bedtime when the wake alarm is dismissed.
        try {
            val alarmHelper = classLoader.loadClass(CLS_ALARM_HELPER)
            val alarm = classLoader.loadClass(CLS_ALARM)
            val dismissAlarm = alarmHelper.getDeclaredMethod("dismissAlarm", Context::class.java, alarm)
            module.hook(dismissAlarm)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val result = chain.proceed()
                        try {
                            val dismissed = chain.getArg(1) ?: return result
                            val id = dismissed.javaClass.getField("id").getInt(dismissed)
                            log("dismissAlarm called with id=$id")
                            if (id == Int.MIN_VALUE) {
                                val context = chain.getArg(0) as Context
                                classLoader.loadClass(CLS_ZEN_MODE_UTIL)
                                    .getDeclaredMethod("exitZenMode", Context::class.java)
                                    .invoke(null, context)
                                log("wake alarm dismissed -> exitZenMode")
                                sendBedtimeState(context, false, "ALARM_DISMISSED")
                            }
                        } catch (t: Throwable) {
                            log("dismiss-driven bedtime exit failed: $t")
                        }
                        return result
                    }
                })
            log("AlarmHelper.dismissAlarm hooked")
        } catch (t: Throwable) {
            log("dismissAlarm not found: ${t.message}")
        }

        // 2b) OS4 alert UI dismiss no longer funnels through dismissAlarm.
        hookAlertUiDismiss(classLoader)

    }

    /**
     * OS4's AlarmAlertFullScreenActivity.dismiss() inlines the dismiss logic
     * (clearNotification/stopKlaxon/tryDeleteOneshot) and then nulls mAlarm,
     * so the alert-UI swipe path never reaches AlarmHelper.dismissAlarm.
     * Hook the dismiss overloads on the activity itself; the alarm must be
     * read BEFORE chain.proceed() because the original sets mAlarm=null.
     */
    private fun hookAlertUiDismiss(classLoader: ClassLoader) {
        try {
            val activityCls = classLoader.loadClass(CLS_ALERT_ACTIVITY)
            // Only the 3-arg implementation contains the dismiss logic. Hooking
            // the 2-arg wrapper too would make one gesture exit bedtime twice.
            // Both call forms reach this implementation because the wrapper
            // invokes it directly.
            for (method in activityCls.declaredMethods.filter {
                it.name == "dismiss" && it.parameterTypes.size == 3 &&
                        it.parameterTypes.all { type -> type == Boolean::class.javaPrimitiveType }
            }) {
                val params = method.parameterTypes
                module.hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(object : XposedInterface.Hooker {
                        override fun intercept(chain: XposedInterface.Chain): Any? {
                            // The original method nulls mAlarm, so capture it first. Never
                            // let reflection failures block the real alarm dismissal.
                            val captured = try {
                                val self = HookUtils.getThisObject(chain) ?: return chain.proceed()
                                Triple(self, self.javaClass.getField("mAlarm").get(self),
                                    chain.getArg(0) as? Boolean ?: false)
                            } catch (t: Throwable) {
                                log("alert-UI alarm capture failed: " + t.message)
                                null
                            }
                            val result = chain.proceed()
                            if (captured != null) {
                                val (self, alarm, killed) = captured
                                try {
                                    if (alarm != null && !killed) {
                                        val id = alarm.javaClass.getField("id").getInt(alarm)
                                        if (id == Int.MIN_VALUE) {
                                            val context = self as Context
                                            classLoader.loadClass(CLS_ZEN_MODE_UTIL)
                                                .getDeclaredMethod("exitZenMode", Context::class.java)
                                                .invoke(null, context)
                                            log("wake alarm dismissed via alert UI -> exitZenMode")
                                            sendBedtimeState(context, false, "ALARM_DISMISSED")
                                        }
                                    }
                                } catch (t: Throwable) {
                                    log("alert-UI dismiss hook failed: " + t.message)
                                }
                            }
                            return result
                        }
                    })
                log("AlarmAlertFullScreenActivity.dismiss(" + params.size + " args) hooked")
            }
        } catch (t: Throwable) {
            log("alert activity dismiss hook not installed: " + t.message)
        }
    }

    /** Wake alarm lives in the sleep_alarms provider with id Integer.MIN_VALUE. */
    private fun isWakeAlarmEnabled(context: Context, classLoader: ClassLoader): Boolean =
        try {
            val wakeAlarm = classLoader.loadClass(CLS_BEDTIME_UTIL)
                .getDeclaredMethod("getWakeAlarm", Context::class.java)
                .invoke(null, context) ?: return false
            wakeAlarm.javaClass.getField("enabled").getBoolean(wakeAlarm)
        } catch (_: Throwable) {
            false
        }

    /**
     * True while bedtime is active AND a wake-alarm session is live (the alarm
     * fired and was not dismissed — ringing right now or snooze pending). In
     * that state AlarmHelper.setZenMode's time-window exit must be held: it
     * fires from miui.intent.action.ALARM_CHANGED (async via AlarmInitReceiver)
     * after every ring/snooze re-arm, from doInWakeTime at ring time, and from
     * boot/time-change catch-up — none of which is the user ending the alarm.
     *
     * Settings-driven exits are not held: turning off the bedtime master switch
     * or the DND integration flips isBedtimeOpen/getDisturbanceState false
     * BEFORE setZenMode runs, so those calls fail the checks here and exit
     * normally. A config whose wake alarm is off never starts a session, so its
     * wake-time doInWakeTime (armed via ACTION_REACH_WAKE_TIME) still ends
     * bedtime — bedtime is never left without an end trigger.
     */
    private fun shouldHoldWakeTimeExit(context: Context, classLoader: ClassLoader): Boolean =
        try {
            if (!readInZenMode(context, classLoader, false)) {
                false
            } else {
                val bedtimeUtil = classLoader.loadClass(CLS_BEDTIME_UTIL)
                val open = bedtimeUtil.getDeclaredMethod("isBedtimeOpen", Context::class.java)
                    .invoke(null, context) as? Boolean ?: false
                val disturbance = bedtimeUtil
                    .getDeclaredMethod("getDisturbanceState", Context::class.java)
                    .invoke(null, context) as? Boolean ?: false
                val wakeAlarm = bedtimeUtil.getDeclaredMethod("getWakeAlarm", Context::class.java)
                    .invoke(null, context)
                open && disturbance && wakeAlarm != null &&
                    (wakeAlarmSessionActive || isWakeAlarmSnoozePending(context, classLoader))
            }
        } catch (t: Throwable) {
            log("shouldHoldWakeTimeExit failed: ${t.message}")
            false
        }

    /** DeskClock persists snoozed alarm ids in AlarmClock/snooze_ids, so a
     *  pending wake-alarm snooze is detectable even after a process restart. */
    private fun isWakeAlarmSnoozePending(context: Context, classLoader: ClassLoader): Boolean =
        try {
            val prefs = classLoader.loadClass(CLS_FBE_UTIL).getDeclaredMethod(
                "getSharedPreferences", Context::class.java,
                String::class.java, Int::class.javaPrimitiveType
            ).invoke(null, context, PREFS_ALARM_CLOCK, 0) as android.content.SharedPreferences
            prefs.getStringSet(KEY_SNOOZE_IDS, null)?.contains(Int.MIN_VALUE.toString()) == true
        } catch (_: Throwable) {
            false
        }

    /**
     * AlarmService.handleAlarm is the funnel every alarm ring goes through —
     * the first fire and every snooze re-fire. For the wake alarm it marks the
     * session live BEFORE the original runs, so both the nested doInWakeTime
     * and the ALARM_CHANGED-driven setZenMode that follow hold their zen exit
     * until the dismiss gesture. The ThreadLocal additionally scopes the
     * one-shot auto-disable nested inside the ring path (see hookAlarmEnable).
     */
    private fun hookWakeAlarmRingSession(classLoader: ClassLoader) {
        try {
            val serviceCls = classLoader.loadClass(CLS_ALARM_SERVICE)
            val alarmCls = classLoader.loadClass(CLS_ALARM)
            val handleAlarm = serviceCls.getDeclaredMethod(
                "handleAlarm", alarmCls, java.lang.Boolean.TYPE
            )
            module.hook(handleAlarm)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val alarm = chain.getArg(0)
                        val isWakeAlarm = try {
                            alarm?.javaClass?.getField("id")?.getInt(alarm) == Int.MIN_VALUE
                        } catch (_: Throwable) {
                            false
                        }
                        if (!isWakeAlarm) return chain.proceed()
                        wakeAlarmSessionActive = true
                        inWakeAlarmRingChain.set(true)
                        try {
                            return chain.proceed()
                        } finally {
                            inWakeAlarmRingChain.set(false)
                        }
                    }
                })
            log("AlarmService.handleAlarm hooked (wake-alarm session)")
        } catch (t: Throwable) {
            log("handleAlarm not found: ${t.message}")
        }
    }

    /**
     * Swiping away the snoozed wake alarm's notification cancels the pending
     * snooze (AlarmReceiver ACTION_SNOOZE_CANCEL -> AlarmHelper.cancelSnoozedAlarm)
     * — the alarm will not ring again, so it counts as dismissing this alarm
     * and ends bedtime. (Snoozing itself never reaches this method.)
     */
    private fun hookWakeAlarmSnoozeCancel(classLoader: ClassLoader) {
        try {
            val alarmHelper = classLoader.loadClass(CLS_ALARM_HELPER)
            val cancelSnoozed = alarmHelper.getDeclaredMethod(
                "cancelSnoozedAlarm", Context::class.java, Int::class.javaPrimitiveType
            )
            module.hook(cancelSnoozed)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        val result = chain.proceed()
                        try {
                            val alarmId = chain.getArg(1) as? Int ?: return result
                            val context = chain.getArg(0) as? Context ?: return result
                            if (alarmId == Int.MIN_VALUE &&
                                readInZenMode(context, classLoader, false)
                            ) {
                                classLoader.loadClass(CLS_ZEN_MODE_UTIL)
                                    .getDeclaredMethod("exitZenMode", Context::class.java)
                                    .invoke(null, context)
                                log("wake alarm snooze canceled -> exitZenMode")
                                sendBedtimeState(context, false, "ALARM_DISMISSED")
                            }
                        } catch (t: Throwable) {
                            log("snooze-cancel hook failed: ${t}")
                        }
                        return result
                    }
                })
            log("AlarmHelper.cancelSnoozedAlarm hooked")
        } catch (t: Throwable) {
            log("cancelSnoozedAlarm not found: ${t.message}")
        }
    }

    /**
     * Every official bedtime transition funnels through
     * ZenModeUtil.enterZenMode/exitZenMode:
     *  - scheduled sleep time  -> AlarmReceiver ACTION_ENTER_ZENMODE -> enterZenMode
     *  - scheduled wake time   -> BedtimeUtil.doInWakeTime -> setZenMode -> exitZenMode
     *  - manual toggle in the Clock app -> same pair
     * After each call we read the persisted inZenMode flag (ground truth on
     * SDK 30+) and push it to our app so its 睡眠模式 UI tracks the official
     * state even when the change didn't come from us.
     */
    private fun hookBedtimeStateSignals(classLoader: ClassLoader) {
        val zenModeUtil = try {
            classLoader.loadClass(CLS_ZEN_MODE_UTIL)
        } catch (t: Throwable) {
            log("ZenModeUtil not found: ${t.message}")
            return
        }
        for ((name, fallback) in listOf("enterZenMode" to true, "exitZenMode" to false)) {
            val method = try {
                zenModeUtil.getDeclaredMethod(name, Context::class.java)
            } catch (t: Throwable) {
                log("$name not found: ${t.message}")
                continue
            }
            module.hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept(object : XposedInterface.Hooker {
                    override fun intercept(chain: XposedInterface.Chain): Any? {
                        if (name == "exitZenMode" && suppressSetZenModeExit.get() == true) {
                            zenTransitionHandled.set(true)
                            try {
                                val heldContext = chain.getArg(0) as? Context
                                if (heldContext != null) {
                                    val active = readInZenMode(heldContext, classLoader, true)
                                    sendBedtimeState(heldContext, active, "WAKE_TIME_HOLD")
                                }
                                log("wake-time exitZenMode suppressed")
                            } catch (t: Throwable) {
                                log("wake-time exit suppression failed: $t")
                            }
                            return null
                        }
                        val context = chain.getArg(0) as? Context
                        val ready = context != null && isBedtimeReady(context, classLoader)
                        val result = chain.proceed()
                        if (context == null || !ready) return result
                        zenTransitionHandled.set(true)
                        // A real (unsuppressed) exit ends the wake-alarm session:
                        // dismiss, snooze cancel, skip-once, and manual mode-off
                        // all funnel through exitZenMode.
                        if (name == "exitZenMode") {
                            wakeAlarmSessionActive = false
                            externalBedtimeActive = false
                        }
                        try {
                            val active = readInZenMode(context, classLoader, fallback)
                            sendBedtimeState(context, active, if (active) "ZEN_ENTERED" else "ZEN_EXITED")
                        } catch (t: Throwable) {
                            log("bedtime state broadcast failed: $t")
                        }
                        return result
                    }
                })
        }
        log("ZenModeUtil enter/exit hooked")

        // Keep the wake-alarm hold around AlarmHelper.setZenMode and emit a fallback
        // signal only if inZenMode changes without hitting ZenModeUtil directly.
        hookAlarmHelperSetZenMode(classLoader)

    }

    /**
     * AlarmHelper.setZenMode is the time-aware entry used by the scheduled sleep
     * start/stop sequence. It returns early while sleep is unsupported or the user
     * is locked in Direct Boot, and otherwise delegates to ZenModeUtil.enterZenMode
     * or exitZenMode (which already broadcast the persisted BedtimeAlarm/inZenMode
     * flag). Avoid reading Settings.System.silence_mode because HyperOS 4 routes
     * SoundMode.setZenModeOn through NotificationManager.setZenMode without writing
     * silence_mode.
     */
    private fun hookAlarmHelperSetZenMode(classLoader: ClassLoader) {
        val alarmHelper = try {
            classLoader.loadClass(CLS_ALARM_HELPER)
        } catch (t: Throwable) {
            log("AlarmHelper not found for setZenMode: ${t.message}")
            return
        }
        val setZenMode = try {
            alarmHelper.getDeclaredMethod("setZenMode", Context::class.java)
        } catch (t: Throwable) {
            log("setZenMode not found: ${t.message}")
            return
        }
        module.hook(setZenMode)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(object : XposedInterface.Hooker {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val context = chain.getArg(0) as? Context ?: return chain.proceed()
                    if (!isBedtimeReady(context, classLoader)) return chain.proceed()
                    // 睡眠会话进行中（闹钟已响未关/贪睡待响）时，setZenMode 的
                    // 时间窗退出分支一律按住——响铃/贪睡导致的 ALARM_CHANGED 也会
                    // 异步走到这里。睡眠模式只能被"关闭本次闹钟"结束；下一晚的
                    // ACTION_ENTER_ZENMODE 调度仍会照常执行。
                    val wasSuppressed = suppressSetZenModeExit.get() == true
                    val hold = !wasSuppressed && shouldHoldWakeTimeExit(context, classLoader)
                    val wasInZen = readInZenMode(context, classLoader, false)
                    val hadOuterTransition = zenTransitionHandled.get() == true
                    zenTransitionHandled.set(false)
                    if (hold) suppressSetZenModeExit.set(true)
                    try {
                        val result = chain.proceed()
                        try {
                            if (zenTransitionHandled.get() != true && suppressSetZenModeExit.get() != true) {
                                val nowInZen = readInZenMode(context, classLoader, wasInZen)
                                if (nowInZen != wasInZen) {
                                    sendBedtimeState(
                                        context,
                                        nowInZen,
                                        if (nowInZen) "ZEN_ENTERED" else "ZEN_EXITED"
                                    )
                                }
                            }
                        } catch (t: Throwable) {
                            log("setZenMode broadcast failed: $t")
                        }
                        return result
                    } finally {
                        if (hold) suppressSetZenModeExit.set(false)
                        zenTransitionHandled.set(hadOuterTransition)
                    }
                }
            })
        log("AlarmHelper.setZenMode hooked")
    }

    /** Matches DeskClock's entry guard in AlarmHelper.setZenMode and ZenModeUtil. */
    private fun isBedtimeReady(context: Context, classLoader: ClassLoader): Boolean {
        val unlocked = runCatching {
            context.getSystemService(UserManager::class.java)?.isUserUnlocked != false
        }.getOrDefault(true)
        if (!unlocked) return false
        return runCatching {
            classLoader.loadClass(CLS_MIUI_SDK)
                .getDeclaredMethod("isSupportSleep")
                .invoke(null) as? Boolean != false
        }.getOrDefault(true)
    }

    private fun hookAlarmSkip(classLoader: ClassLoader) {
        val alarmHelper = try {
            classLoader.loadClass(CLS_ALARM_HELPER)
        } catch (t: Throwable) {
            log("AlarmHelper not found: ${t.message}")
            return
        }

        val skipMethod = try {
            alarmHelper.getDeclaredMethod("skipAlarmForOnce", Context::class.java, Integer.TYPE)
        } catch (t: Throwable) {
            log("skipAlarmForOnce not found: ${t.message}")
            return
        }

        module.hook(skipMethod)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(object : XposedInterface.Hooker {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val result = chain.proceed()
                    try {
                        val context = chain.getArg(0) as? Context ?: return result
                        val alarmId = chain.getArg(1) as? Int ?: 0
                        if (alarmId == Int.MIN_VALUE) {
                            log("Bedtime alarm skipped manually in DeskClock")
                            if (readInZenMode(context, classLoader, false)) {
                                // Skip during an ACTIVE sleep period: report the skip
                                // FIRST so the engine records a manual dismiss (guards
                                // against a stale ON re-activating tonight). The
                                // ZEN_EXITED emitted by exitActiveBedtime below then
                                // arrives second and is a no-op.
                                sendBedtimeState(context, false, "SKIP_ONCE_ACTIVE")
                                val controller = BedtimeController(context, classLoader) { msg -> log(msg) }
                                val steps = controller.exitActiveBedtime()
                                log("skip during active bedtime -> exitActiveBedtime: ${steps.joinToString { it.format() }}")
                            } else {
                                // Idle pre-skip: DeskClock skips the next bedtime itself.
                                sendBedtimeState(context, false, "SKIP_ONCE_IDLE")
                            }
                        }
                    } catch (t: Throwable) {
                        log("skip hook broadcast failed: $t")
                    }
                    return result
                }
            })
        log("skipAlarmForOnce hooked")

    }

    private fun hookAlarmEnable(classLoader: ClassLoader) {
        val alarmHelper = try {
            classLoader.loadClass(CLS_ALARM_HELPER)
        } catch (t: Throwable) {
            log("AlarmHelper not found: ${t.message}")
            return
        }

        val enableMethod = try {
            alarmHelper.getDeclaredMethod("enableAlarm", Context::class.java, Integer.TYPE, java.lang.Boolean.TYPE)
        } catch (t: Throwable) {
            log("enableAlarm not found: ${t.message}")
            return
        }

        module.hook(enableMethod)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(object : XposedInterface.Hooker {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val result = chain.proceed()
                    try {
                        val context = chain.getArg(0) as? Context ?: return result
                        val alarmId = chain.getArg(1) as? Int ?: 0
                        val enabled = chain.getArg(2) as? Boolean ?: false
                        if (alarmId == Int.MIN_VALUE && !enabled) {
                            if (inWakeAlarmRingChain.get() == true) {
                                // AlarmService.handleAlarm auto-disables a
                                // non-repeating wake alarm when it FIRES — that is
                                // not the user turning the alarm off, so bedtime
                                // must wait for the actual dismiss gesture.
                                log("wake alarm auto-disabled on ring (one-shot); bedtime waits for dismiss")
                            } else {
                                log("Bedtime wake alarm disabled permanently via AlarmHelper.enableAlarm")

                                // OS4 routes permanent alarm disable through this helper.
                                classLoader.loadClass(CLS_ZEN_MODE_UTIL)
                                    .getDeclaredMethod("exitZenMode", Context::class.java)
                                    .invoke(null, context)
                                log("wake alarm disabled -> exitZenMode")

                                // Then send the bedtime state signal
                                sendBedtimeState(context, false, "ALARM_DISABLED")
                            }
                        }
                    } catch (t: Throwable) {
                        log("enableAlarm hook failed: $t")
                    }
                    return result
                }
            })
        log("enableAlarm hooked")
    }

    /**
     * OS4 AlarmService only accepts AlarmHelper.ALARM_ALERT_ACTION and the timer
     * alert action in onStartCommand. The actual dismiss flow is handled by the
     * OS4 AlarmHelper.dismissAlarm(Context, Alarm) hook above.
     */
    private fun hookAlarmRinging(classLoader: ClassLoader) {
        val alarmService = try {
            classLoader.loadClass(CLS_ALARM_SERVICE)
        } catch (t: Throwable) {
            log("AlarmService not found: ${t.message}")
            return
        }
        val onStartCommand = try {
            alarmService.getDeclaredMethod(
                "onStartCommand",
                Intent::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
        } catch (t: Throwable) {
            log("AlarmService.onStartCommand not found: ${t.message}")
            return
        }
        module.hook(onStartCommand)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept(object : XposedInterface.Hooker {
                override fun intercept(chain: XposedInterface.Chain): Any? {
                    val result = chain.proceed()
                    try {
                        val intent = chain.getArg(0) as? Intent
                        val action = intent?.action ?: ""
                        if (action == ACTION_DESKCLOCK_ALARM_ALERT) {
                            val getThisObjectMethod = (chain as Any).javaClass.getMethod("getThisObject")
                            val service = getThisObjectMethod.invoke(chain) as? Context
                            service?.let {
                                sendIdentifiedBroadcast(it, Intent(Protocol.ACTION_ALARM_RINGING)
                                    .setPackage(Protocol.FRAMEWORK_PACKAGE))
                            }
                            log("alarm ringing detected: $action")
                        }
                    } catch (t: Throwable) {
                        log("alarm ringing hook failed: $t")
                    }
                    return result
                }
            })
        log("AlarmService.onStartCommand hooked")
    }

    /** OS4 ZenModeUtil persists its state in BedtimeAlarm/inZenMode. */
    private fun readInZenMode(context: Context, classLoader: ClassLoader, fallback: Boolean): Boolean =
        try {
            val fbe = classLoader.loadClass(CLS_FBE_UTIL)
            val prefs = fbe.getDeclaredMethod(
                "getSharedPreferences", Context::class.java,
                String::class.java, Int::class.javaPrimitiveType
            ).invoke(null, context, "BedtimeAlarm", 0) as android.content.SharedPreferences
            prefs.getBoolean(KEY_IN_ZENMODE, fallback)
        } catch (_: Throwable) {
            fallback
        }

    /** Single funnel for all bedtime-state pushes to system_server. */
    private fun sendBedtimeState(context: Context, active: Boolean, reason: String) {
        sendIdentifiedBroadcast(context, Intent(Protocol.ACTION_BEDTIME_ACTIVE).apply {
            setPackage(Protocol.FRAMEWORK_PACKAGE)
            putExtra(Protocol.EXTRA_IN_SLEEP_MODE, active)
            putExtra(Protocol.EXTRA_BEDTIME_REASON, reason)
            putExtra(Protocol.EXTRA_EVENT_TIME, System.currentTimeMillis())
        })
        log("bedtime state -> active=$active reason=$reason")
    }

    private fun registerReceiver(app: Application, classLoader: ClassLoader) {
        val controller = BedtimeController(app, classLoader) { msg -> log(msg) }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val results: List<StepResult> = when (intent.action) {
                    Protocol.ACTION_APPLY_SCHEDULE -> controller.applySchedule(
                        sleepHour = intent.getIntExtra(Protocol.EXTRA_SLEEP_HOUR, 22),
                        sleepMin = intent.getIntExtra(Protocol.EXTRA_SLEEP_MIN, 30),
                        wakeHour = intent.getIntExtra(Protocol.EXTRA_WAKE_HOUR, 7),
                        wakeMin = intent.getIntExtra(Protocol.EXTRA_WAKE_MIN, 0),
                        repeatDays = intent.getIntExtra(Protocol.EXTRA_REPEAT_DAYS, Protocol.EVERY_DAY)
                    )
                    Protocol.ACTION_START_BEDTIME -> controller.startBedtime()
                    Protocol.ACTION_STOP_BEDTIME -> controller.stopBedtime()
                    Protocol.ACTION_SHOW_SLEEP_NOTIFICATION -> controller.showSleepNotification()
                    Protocol.ACTION_ENABLE_WAKE_ALARM -> controller.enableWakeAlarm()
                    Protocol.ACTION_DISABLE_WAKE_ALARM -> controller.disableWakeAlarm()
                    Protocol.ACTION_SKIP_WAKE_ALARM_ONCE -> controller.skipWakeAlarmOnce()
                    Protocol.ACTION_EXIT_BEDTIME -> controller.exitActiveBedtime()
                    Protocol.ACTION_SET_SLEEP_REMINDER -> controller.setSleepReminder(
                        intent.getIntExtra(Protocol.EXTRA_REMINDER_MINUTES, 15)
                    )
                    Protocol.ACTION_DISABLE_BEDTIME -> controller.disableBedtime()
                    Protocol.ACTION_QUERY_STATE -> emptyList()
                    Protocol.ACTION_QUERY_SCHEDULE -> emptyList()
                    android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED -> {
                        handleZenModeChange(context, controller)
                    }
                    else -> return
                }
                log("${intent.action} -> ${results.joinToString { it.format() }}")
                // Report DeskClock's own bedtime-active flag (inZenMode pref),
                // falling back to the powerkeeper sleep state — the two can
                // disagree right after a manual start (zen only), and the UI
                // must track the flag that enter/exitZenMode actually set.
                val result = scheduleResult(
                    results,
                    readInZenMode(app, classLoader, controller.querySleepModeState()),
                    controller.querySchedule(), controller.querySleepReminder()
                )
                if (isOrderedBroadcast) {
                    setResult(Activity.RESULT_OK, null, result)
                } else {
                    sendIdentifiedBroadcast(app, Intent(Protocol.ACTION_RESULT).apply {
                        setPackage(Protocol.MODULE_PACKAGE)
                        putExtras(result)
                    })
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(Protocol.ACTION_APPLY_SCHEDULE)
            addAction(Protocol.ACTION_START_BEDTIME)
            addAction(Protocol.ACTION_STOP_BEDTIME)
            addAction(Protocol.ACTION_SHOW_SLEEP_NOTIFICATION)
            addAction(Protocol.ACTION_ENABLE_WAKE_ALARM)
            addAction(Protocol.ACTION_DISABLE_WAKE_ALARM)
            addAction(Protocol.ACTION_SKIP_WAKE_ALARM_ONCE)
            addAction(Protocol.ACTION_EXIT_BEDTIME)
            addAction(Protocol.ACTION_SET_SLEEP_REMINDER)
            addAction(Protocol.ACTION_DISABLE_BEDTIME)
            addAction(Protocol.ACTION_QUERY_STATE)
            addAction(Protocol.ACTION_QUERY_SCHEDULE)
            addAction(android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        }
        app.registerReceiver(
            receiver, filter,
            Protocol.PERMISSION_CONTROL, null,
            Context.RECEIVER_EXPORTED
        )
        log("command receiver registered in DeskClock")
    }

    /**
     * Handle Android ZenMode changes from other apps (Google Bedtime, Samsung Modes, etc.)
     * When Android bedtime is activated externally, trigger DeskClock bedtime.
     */
    private fun handleZenModeChange(context: Context, controller: BedtimeController): List<StepResult> {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as? android.app.NotificationManager ?: return emptyList()

        // Check if any EXTERNAL AutomaticZenRule with "bedtime" in name is FIRING.
        // Two guards against self-triggering (this runs on every interruption-
        // filter change, including our own DND apply/revert):
        //  1. Exclude our own "HyperModes Bedtime" rule — it is created
        //     setEnabled(true) permanently, so an enabled-check alone always
        //     matched it and restarted bedtime right after every manual turn-off.
        //  2. Require the rule's condition to actually be STATE_TRUE (firing),
        //     not merely enabled.
        val rules = notificationManager.automaticZenRules ?: return emptyList()
        // 自触发 guard（关键）：若自己的 "HyperModes Bedtime" 规则正在 firing，
        // 说明本次过滤器变化来自我们自己 start/stop bedtime（enable/disableAndroidBedtimeMode
        // 会改变中断过滤器并触发本回调）。此时绝不能据此再 start/stop，否则 start 会
        // 刚启动就被 stopBedtime 打断、stop 会重复触发。
        val ownRuleFiring = rules.values.any { rule ->
            rule.name == BedtimeController.BEDTIME_RULE_NAME && isRuleFiring(rule)
        }
        if (ownRuleFiring) return emptyList()

        val bedtimeActive = rules.values.any { rule ->
            rule.isEnabled &&
                    rule.name.contains("bedtime", ignoreCase = true) &&
                    !rule.name.contains("hypermodes", ignoreCase = true) &&
                    isRuleFiring(rule)
        }

        val currentlyInSleep = controller.querySleepModeState()

        // Sync state: if Android bedtime is on but DeskClock is off, start it
        if (bedtimeActive && !currentlyInSleep) {
            externalBedtimeActive = true
            log("Android bedtime activated externally, starting DeskClock bedtime")
            return controller.startBedtime()
        }
        // If Android bedtime is off but DeskClock is on, stop it
        else if (!bedtimeActive && externalBedtimeActive) {
            externalBedtimeActive = false
            if (currentlyInSleep) {
                log("Android bedtime deactivated externally, stopping DeskClock bedtime")
                return controller.stopBedtime()
            }
        }

        return emptyList()
    }

    /**
     * True if the rule's condition is currently STATE_TRUE (i.e. the rule is
     * firing, not just enabled). AutomaticZenRule.getCondition() is @SystemApi —
     * absent from the compile-time android.jar, but callable via reflection
     * inside DeskClock, which as a system app passes hidden-API enforcement.
     * Falls back to "has a conditionId" so external rules still register if the
     * lookup ever fails.
     */
    private fun isRuleFiring(rule: android.app.AutomaticZenRule): Boolean = try {
        val condition = rule.javaClass.getMethod("getCondition").invoke(rule)
            as? android.service.notification.Condition
        condition?.state == android.service.notification.Condition.STATE_TRUE
    } catch (t: Throwable) {
        rule.conditionId != null
    }

    private fun scheduleResult(
        results: List<StepResult>, inSleepMode: Boolean,
        schedule: ScheduleInfo?, reminderMinutes: Int?
    ) = Bundle().apply {
        putStringArray(Protocol.EXTRA_STEPS, results.map { it.format() }.toTypedArray())
        putBoolean(Protocol.EXTRA_IN_SLEEP_MODE, inSleepMode)
        if (reminderMinutes != null) putInt(Protocol.EXTRA_REMINDER_MINUTES, reminderMinutes)
        if (schedule != null) {
            putInt(Protocol.EXTRA_SLEEP_HOUR, schedule.sleepHour)
            putInt(Protocol.EXTRA_SLEEP_MIN, schedule.sleepMin)
            putInt(Protocol.EXTRA_WAKE_HOUR, schedule.wakeHour)
            putInt(Protocol.EXTRA_WAKE_MIN, schedule.wakeMin)
            putBoolean(Protocol.EXTRA_WAKE_ENABLED, schedule.wakeEnabled)
            putInt(Protocol.EXTRA_REPEAT_DAYS, schedule.repeatDays)
            putBoolean(Protocol.EXTRA_BEDTIME_CONFIGURED, schedule.bedtimeConfigured)
            putBoolean(Protocol.EXTRA_IS_SKIPPED, schedule.isSkipped)
        }
    }

    private fun sendIdentifiedBroadcast(context: Context, intent: Intent) {
        val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true)
        context.sendBroadcast(intent, null, options.toBundle())
    }

    private fun registerPackageLifecycleReceiver(app: Application, classLoader: ClassLoader) {
        val controller = BedtimeController(app, classLoader) { msg -> log(msg) }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val action = PackageLifecyclePolicy.classify(
                    intent, Protocol.MODULE_PACKAGE
                )
                
                if (action == PackageLifecyclePolicy.Action.REMOVE) {
                    log("HyperModes removal detected in DeskClock, disabling bedtime")
                    val results = controller.disableBedtime()
                    log("disableBedtime results: ${results.joinToString { it.format() }}")
                }
            }
        }
        
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
            addDataScheme("package")
        }
        
        app.registerReceiver(receiver, filter)
        log("Package lifecycle receiver registered in DeskClock")
    }

    private fun log(msg: String) = module.log(Log.WARN, TAG, msg)

    companion object {
        private const val TAG = "HyperModes"
        private const val CLS_ZEN_MODE_UTIL = "com.android.deskclock.alarm.bedtime.ZenModeUtil"
        private const val CLS_BEDTIME_UTIL = "com.android.deskclock.alarm.bedtime.BedtimeUtil"
        private const val CLS_ALARM_HELPER = "com.android.deskclock.util.AlarmHelper"
        private const val CLS_ALARM = "com.android.deskclock.Alarm"
        private const val CLS_FBE_UTIL = "com.android.deskclock.util.FBEUtil"
        private const val CLS_MIUI_SDK = "com.android.deskclock.addition.MiuiSdk"
        private const val KEY_IN_ZENMODE = "inZenMode"
        private const val ACTION_DESKCLOCK_ALARM_ALERT = "com.android.deskclock.ALARM_ALERT"
        private const val CLS_ALERT_ACTIVITY = "com.android.deskclock.alarm.alert.AlarmAlertFullScreenActivity"
        private const val CLS_ALARM_SERVICE = "com.android.deskclock.alarm.alert.AlarmService"
        private const val PREFS_ALARM_CLOCK = "AlarmClock"
        private const val KEY_SNOOZE_IDS = "snooze_ids"
    }
}
