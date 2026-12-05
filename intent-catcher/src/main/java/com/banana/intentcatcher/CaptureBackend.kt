package com.banana.intentcatcher

import android.content.Context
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
    return packageManager.getInstalledApplications(0)
        .map { AppInfo(it.packageName, it.loadLabel(packageManager).toString()) }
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
        val parser = CaptureLogParser(packageName)
        val process = startRootProcess(logcatCommand())
        val lines = Channel<String>(capacity = 64)
        try {
            launch {
                try {
                    process.inputStream.bufferedReader().useLines { output ->
                        for (line in output) {
                            if (parser.matchesPackage(line)) lines.send(line)
                        }
                    }
                } finally {
                    lines.close()
                }
            }
            collectIntents(lines, parser, onRawLog, onIntent)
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
        logcat -b main -b system -b crash -b events -v time -T '$since' '*:V' &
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
    parser: CaptureLogParser,
    onRawLog: (String) -> Unit,
    onIntent: (CapturedIntent) -> Unit,
) {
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
        val intent = parser.parse(line) ?: continue
        if (pending == null || !pending.isSameOperation(intent)) {
            if (pending != null) withContext(Dispatchers.Main.immediate) { onIntent(pending) }
            deadlineMillis = System.nanoTime() / 1_000_000L + GROUP_WINDOW_MS
            best = intent
        } else if (intent.score > pending.score) {
            best = intent
        }
    }
}

internal fun CapturedIntent.isSameOperation(other: CapturedIntent): Boolean =
    method == other.method &&
        component.normalizedComponent() == other.component.normalizedComponent() &&
        action == other.action && data == other.data &&
        (component.isNotEmpty() || action.isNotEmpty())

private fun String.normalizedComponent(): String {
    val packageName = substringBefore('/')
    val className = substringAfter('/', "")
    return if (className.startsWith('.')) "$packageName/$packageName$className" else this
}

private val actionPattern = Regex("""act=([^\s}]+)""")
private val componentPattern = Regex("""cmp=([^\s}]+)""")
private val dataPattern = Regex("""dat=([^\s}]+)""")
private val componentInfoPattern = Regex("""ComponentInfo\{([^}]+)\}""")
private val broadcastActionPattern = Regex("""Intent \{ ([^\s]+)""")
private val bundlePattern = Regex("""Bundle\[.*?\]""")
private val eventLogPattern = Regex(
    """\b[VDIWEF]/(wm_create_activity|wm_new_intent|am_proc_start)\(\s*\d+\):\s*\[(.*)]$"""
)

internal class CaptureLogParser(private val packageName: String) {
    private val escapedPackage = Regex.escape(packageName)
    private val packageToken = Regex("""(?<![\w.])$escapedPackage(?![\w.])""")
    private val packageComponent = Regex("""(?<![\w.])($escapedPackage/[^\s},]+)""")
    private val actionPrefix = "$packageName."

    fun matchesPackage(line: String): Boolean {
        if (!line.contains(packageName)) return false
        return packageToken.containsMatchIn(line) ||
            (packageName != "android" && actionPattern.extract(line).startsWith(actionPrefix))
    }

    fun parse(line: String): CapturedIntent? {
        val event = eventLogPattern.find(line) ?: return parseLogLine(line, packageComponent)
        val (tag, payload) = event.destructured
        val method: String
        val component: String
        var action = ""
        var data = ""
        if (tag == "am_proc_start") {
            val fields = payload.split(',', limit = 6)
            if (fields.size != 6) return null
            method = when (fields[4].trim()) {
                "service" -> "START_SERVICE"
                "bound-service" -> "BIND_SERVICE"
                "broadcast" -> "BROADCAST"
                else -> return null
            }
            component = fields[5].trim().removeSurrounding("{", "}")
        } else {
            val fields = payload.split(',', limit = 7)
            if (fields.size != 7 || ',' !in fields[6]) return null
            method = "START_ACTIVITY"
            component = fields[3].trim()
            action = fields[4].trim().takeUnless { it == "NULL" }.orEmpty()
            // The URI can contain commas. The flags are always the last field.
            data = fields[6].substringBeforeLast(',').trim().takeUnless { it == "NULL" }.orEmpty()
        }
        // A process name or shared system UID does not uniquely identify the target package.
        if (!component.startsWith("$packageName/")) return null

        return CapturedIntent(
            timestamp = System.currentTimeMillis(),
            method = method,
            action = action,
            component = component,
            data = data,
            extras = "",
            rawLog = line,
            score = calculateScore(action, "", method) - 1, // Prefer the text log when it describes the same operation.
        )
    }
}

private fun parseLogLine(line: String, packageComponent: Regex): CapturedIntent? {
    val method: String
    val component: String
    var action = actionPattern.extract(line)
    val data = dataPattern.extract(line)
    when {
        line.contains("START u") && line.contains("{") -> {
            method = "START_ACTIVITY"
            component = componentPattern.extract(line)
        }
        line.contains("START_SERVICE") || line.contains("startService") || line.contains("Starting service") -> {
            method = "START_SERVICE"
            component = componentPattern.extract(line)
                .ifEmpty { componentInfoPattern.extract(line) }
                .ifEmpty { packageComponent.extract(line) }
            if (component.isEmpty()) return null
        }
        line.contains("Broadcast:") || line.contains("sendBroadcast") || line.contains("BroadcastQueue") -> {
            method = "BROADCAST"
            action = action.ifEmpty { broadcastActionPattern.extract(line).takeUnless { '=' in it }.orEmpty() }
            component = componentPattern.extract(line)
            if (action.isEmpty() && component.isEmpty()) return null
        }
        line.contains("bindService") || line.contains("Bind Service") -> {
            method = "BIND_SERVICE"
            component = componentPattern.extract(line).ifEmpty { packageComponent.extract(line) }
            if (component.isEmpty()) return null
        }
        line.contains("Intent {") && (line.contains("act=") || line.contains("cmp=")) -> {
            method = "INTENT"
            component = componentPattern.extract(line)
            if (action.isEmpty() && component.isEmpty()) return null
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
