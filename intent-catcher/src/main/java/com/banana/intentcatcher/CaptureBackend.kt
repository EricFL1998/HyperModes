package com.banana.intentcatcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ChannelResult
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class AppInfo(
    val packageName: String,
    val label: String,
)

data class CapturedIntent(
    val timestamp: Long,
    val method: String,
    val action: String,
    val component: String,
    val data: String,
    val extras: String,
    val rawLog: String,
    val score: Int = 0,
)

internal fun loadInstalledApps(context: Context): List<AppInfo> {
    val packageManager = context.packageManager
    val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        .map { AppInfo(it.activityInfo.packageName, it.loadLabel(packageManager).toString()) }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

internal suspend fun checkRootAccess(): Boolean = withContext(Dispatchers.IO) {
    var process: Process? = null
    try {
        process = startRootProcess("exec id -u")
        process.outputStream.close()
        process.awaitExit(15_000L) == 0 &&
            process.inputStream.bufferedReader().use { it.readLine() } == "0"
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    } finally {
        process?.destroy()
    }
}

internal class CaptureSession {
    private val activeRun = AtomicReference<Job?>(null)

    /** Runs one capture at a time. Both callbacks execute on the main dispatcher. */
    suspend fun run(
        packageName: String,
        onRawLog: (String) -> Unit,
        onIntent: (CapturedIntent) -> Unit,
    ): Unit = coroutineScope {
        require(packageName.isNotBlank())
        val run = coroutineContext.job
        check(activeRun.compareAndSet(null, run)) { "A capture is already running" }
        try {
            withContext(Dispatchers.IO) { capture(packageName, onRawLog, onIntent) }
        } finally {
            activeRun.compareAndSet(run, null)
        }
    }

    /** Requests cancellation. The running coroutine owns and waits for process cleanup. */
    fun stop() {
        activeRun.get()?.cancel()
    }

    private suspend fun capture(
        packageName: String,
        onRawLog: (String) -> Unit,
        onIntent: (CapturedIntent) -> Unit,
    ): Unit = coroutineScope {
        val process = startRootProcess(logcatCommand())
        val lines = Channel<String>(capacity = 64)
        try {
            launch {
                try {
                    process.inputStream.bufferedReader().useLines { output ->
                        for (line in output) {
                            if (line.contains(packageName)) lines.send(line)
                        }
                    }
                } finally {
                    lines.close()
                }
            }
            collectIntents(lines, packageName, onRawLog, onIntent)
            val exitCode = process.awaitExit(PROCESS_EXIT_TIMEOUT_MS)
            if (exitCode != 0) throw IOException("Logcat exited unexpectedly (status ${exitCode ?: "unknown"})")
        } finally {
            lines.cancel()
            withContext(NonCancellable) {
                // Closing stdin tells the root shell's watcher to stop its own logcat process.
                try {
                    process.outputStream.close()
                } finally {
                    if (process.awaitExit(PROCESS_EXIT_TIMEOUT_MS) == null) process.destroy()
                }
            }
        }
    }
}

private const val GROUP_WINDOW_MS = 300L
private const val PROCESS_EXIT_TIMEOUT_MS = 500L

private fun startRootProcess(command: String): Process =
    ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()

private fun logcatCommand(): String {
    val now = System.currentTimeMillis()
    val milliseconds = (now % 1000).toString().padStart(3, '0')
    val since = "${now / 1000}.$milliseconds"
    // Some su implementations launch the shell from a daemon. Tie logcat to our stdin
    // so stopping the su client also stops the privileged child.
    return """
        exec 3<&0
        logcat -v time -T '$since' '*:V' &
        logcat_pid=$!
        (IFS= read -r stop <&3; kill "${'$'}logcat_pid" 2>/dev/null) &
        watcher_pid=$!
        wait "${'$'}logcat_pid"
        status=$?
        kill "${'$'}watcher_pid" 2>/dev/null
        wait "${'$'}watcher_pid" 2>/dev/null
        exit "${'$'}status"
    """.trimIndent()
}

private suspend fun Process.awaitExit(timeoutMillis: Long): Int? = withTimeoutOrNull(timeoutMillis) {
    // Timed Process.waitFor is only available on Android API 26 and above.
    while (true) {
        try {
            return@withTimeoutOrNull exitValue()
        } catch (_: IllegalThreadStateException) {
            delay(25L)
        }
    }
    @Suppress("UNREACHABLE_CODE")
    null
}

@OptIn(ExperimentalCoroutinesApi::class)
private suspend fun collectIntents(
    lines: Channel<String>,
    packageName: String,
    onRawLog: (String) -> Unit,
    onIntent: (CapturedIntent) -> Unit,
) {
    val packageComponent = Regex(Regex.escape(packageName) + """/([^\s]+)""")
    var best: CapturedIntent? = null
    var deadlineMillis = 0L
    while (true) {
        val pending = best
        val result = if (pending == null) {
            lines.receiveCatching()
        } else {
            val remaining = deadlineMillis - System.nanoTime() / 1_000_000L
            select<ChannelResult<String>?> {
                onTimeout(remaining.coerceAtLeast(0L)) { null }
                lines.onReceiveCatching { it }
            }
        }
        if (result == null || result.isClosed) {
            if (pending != null) withContext(Dispatchers.Main.immediate) { onIntent(pending) }
            best = null
            if (result != null) return
            continue
        }

        val line = result.getOrThrow()
        withContext(Dispatchers.Main.immediate) { onRawLog(line) }
        val intent = parseLogLine(line, packageComponent) ?: continue
        if (pending == null) {
            deadlineMillis = System.nanoTime() / 1_000_000L + GROUP_WINDOW_MS
            best = intent
        } else if (intent.score > pending.score) {
            best = intent
        }
    }
}

private val actionPattern = Regex("""act=([^\s}]+)""")
private val componentPattern = Regex("""cmp=([^\s}]+)""")
private val dataPattern = Regex("""dat=([^\s}]+)""")
private val componentInfoPattern = Regex("""ComponentInfo\{([^}]+)\}""")
private val broadcastActionPattern = Regex("""Intent \{ ([^\s]+)""")
private val bundlePattern = Regex("""Bundle\[.*?\]""")

private fun parseLogLine(line: String, packageComponent: Regex): CapturedIntent? {
    val method: String
    val action: String
    val component: String
    val data: String
    when {
        line.contains("START u") && line.contains("{") -> {
            method = "START_ACTIVITY"
            action = actionPattern.extract(line)
            component = componentPattern.extract(line)
            data = dataPattern.extract(line)
        }
        line.contains("START_SERVICE") || line.contains("startService") || line.contains("Starting service") -> {
            method = "START_SERVICE"
            action = ""
            component = componentPattern.extract(line)
                .ifEmpty { componentInfoPattern.extract(line) }
                .ifEmpty { packageComponent.extract(line) }
            if (component.isEmpty()) return null
            data = ""
        }
        line.contains("Broadcast:") || line.contains("sendBroadcast") || line.contains("BroadcastQueue") -> {
            method = "BROADCAST"
            action = actionPattern.extract(line).ifEmpty { broadcastActionPattern.extract(line) }
            if (action.isEmpty()) return null
            component = ""
            data = ""
        }
        line.contains("bindService") || line.contains("Bind Service") -> {
            method = "BIND_SERVICE"
            action = ""
            component = componentPattern.extract(line).ifEmpty { packageComponent.extract(line) }
            if (component.isEmpty()) return null
            data = ""
        }
        line.contains("Intent {") && (line.contains("act=") || line.contains("cmp=")) -> {
            method = "INTENT"
            action = actionPattern.extract(line)
            component = componentPattern.extract(line)
            if (action.isEmpty() && component.isEmpty()) return null
            data = ""
        }
        else -> return null
    }
    val extras = if (line.contains("(has extras)")) {
        bundlePattern.find(line)?.value ?: "(has extras)"
    } else {
        ""
    }
    return CapturedIntent(
        timestamp = System.currentTimeMillis(),
        method = method,
        action = action,
        component = component,
        data = data,
        extras = extras,
        rawLog = line,
        score = calculateScore(action, extras, method),
    )
}

private fun Regex.extract(line: String): String = find(line)?.groupValues?.get(1).orEmpty()

private val highPriorityKeywords = listOf("START", "OPEN", "CLICK", "LAUNCH", "ENTER", "PLAY")
private val mediumPriorityKeywords = listOf("CHANGED", "TOGGLE", "SWITCH", "STATE")
private val lowPriorityKeywords = listOf("META", "INFO", "UPDATE", "SYNC", "DATA", "LYRIC", "STICKER")
private val extraKeywords = listOf("id", "playing", "title", "artist", "uri", "index")

private fun calculateScore(action: String, extras: String, method: String): Int {
    val uppercaseAction = action.uppercase()
    val lowercaseExtras = extras.lowercase()
    var score = 0
    if (highPriorityKeywords.any { uppercaseAction.contains(it) }) score += 100
    if (mediumPriorityKeywords.any { uppercaseAction.contains(it) }) score += 50
    if (lowPriorityKeywords.any { uppercaseAction.contains(it) }) score -= 100
    if (extraKeywords.any { lowercaseExtras.contains(it) }) score += 20
    if (method == "START_ACTIVITY") score += 30
    if (method == "BROADCAST") score += 10
    return score
}
