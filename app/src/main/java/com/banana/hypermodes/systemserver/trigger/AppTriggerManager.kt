package com.banana.hypermodes.systemserver.trigger

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log

class AppTriggerManager(
    private val context: Context,
    private val callback: (String, String, Boolean) -> Unit
) {
    private val activityManager = context.getSystemService(ActivityManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    // The engine owns configuration and delivers callbacks on the main looper.
    // The worker runs only the potentially blocking foreground process query.
    private var thread: HandlerThread? = null
    private var worker: Handler? = null
    private var poll: Runnable? = null
    private var configs: Map<String, List<String>> = emptyMap()
    private var released = false

    fun updateConfigs(newConfigs: Map<String, List<String>>) {
        if (released || configs == newConfigs) return
        val removed = configs.keys - newConfigs.keys
        configs = newConfigs
        poll?.let { worker?.removeCallbacks(it) }
        poll = null
        if (configs.isNotEmpty()) startPolling() else stopWorker()
        removed.forEach { callback(it, "app", false) }
    }

    private fun startPolling() {
        val handler = worker ?: HandlerThread("HyperModes-AppTrigger").let { newThread ->
            newThread.start()
            thread = newThread
            Handler(newThread.looper).also { worker = it }
        }
        val nextPoll = object : Runnable {
            override fun run() {
                val foregroundPackage = getForegroundPackage()
                mainHandler.post {
                    if (poll !== this) return@post
                    try {
                        for ((modeId, packageNames) in configs) {
                            if (poll !== this) break
                            val active = foregroundPackage != null && foregroundPackage in packageNames
                            callback(modeId, "app", active)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Foreground trigger callback failed", e)
                    } finally {
                        if (poll === this) handler.postDelayed(this, POLL_INTERVAL_MS)
                    }
                }
            }
        }
        poll = nextPoll
        handler.post(nextPoll)
    }

    fun release() {
        released = true
        configs = emptyMap()
        poll = null
        stopWorker()
    }

    private fun stopWorker() {
        worker?.removeCallbacksAndMessages(null)
        mainHandler.removeCallbacksAndMessages(null)
        thread?.quitSafely()
        worker = null
        thread = null
    }

    private fun getForegroundPackage(): String? {
        return try {
            activityManager?.runningAppProcesses
                ?.asSequence()
                ?.filter { it.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE }
                ?.minByOrNull { it.importance }
                ?.processName
                ?.substringBefore(':')
        } catch (e: Exception) {
            Log.w(TAG, "Failed to query the foreground app", e)
            null
        }
    }

    private companion object {
        const val TAG = "AppTriggerManager"
        const val POLL_INTERVAL_MS = 2_000L
    }
}
