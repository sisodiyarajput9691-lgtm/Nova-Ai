package com.example.neha

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Persistent crash & exit-reason logger for Neha.
 * Uses process-specific files to avoid concurrent write corruption across main and `:kws`.
 */
object NehaCrashLogger {

    private const val TAG = "NehaCrashLogger"
    private const val MAIN_LOG_FILE = "neha_crash_log.txt"
    private const val KWS_LOG_FILE = "neha_crash_log_kws.txt"
    private const val PREFS_NAME = "neha_crash_meta"
    private const val KEY_LAST_EXIT_TS = "last_recorded_exit_ts"
    private const val MAX_LOG_BYTES = 64 * 1024L

    @Volatile
    private var installed = false

    fun currentProcessName(context: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { Application.getProcessName() }.getOrNull()?.let {
                if (it.isNotBlank()) return it
            }
        }
        return runCatching {
            File("/proc/self/cmdline").readText().trim('\u0000', ' ', '\n', '\r')
        }.getOrDefault(context.packageName).ifBlank { context.packageName }
    }

    fun isMainProcess(context: Context): Boolean {
        return currentProcessName(context) == context.packageName
    }

    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val processName = currentProcessName(appContext)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val trace = formatStackTrace(throwable)
                val entry = buildString {
                    appendLine("=== UNCAUGHT EXCEPTION [${timestampNow()}] ===")
                    appendLine("Process: $processName | Thread: ${thread.name}")
                    appendLine(trace.trimEnd())
                    appendLine()
                }
                appendToFile(appContext, logFileForProcess(appContext, processName), entry)
                Log.e(TAG, "Uncaught exception in $processName/${thread.name}", throwable)
            }
            previousHandler?.uncaughtException(thread, throwable)
        }

        if (isMainProcess(appContext)) {
            recordHistoricalExitReasons(appContext)
        }
    }

    fun recordNonFatal(context: Context?, tag: String, message: String, throwable: Throwable? = null) {
        val logMsg = if (throwable != null) "$message: ${throwable.javaClass.simpleName}: ${throwable.message}" else message
        if (throwable != null) {
            Log.e("Neha/$tag", message, throwable)
        } else {
            Log.w("Neha/$tag", message)
        }
        if (context == null) return

        val appContext = context.applicationContext
        val processName = currentProcessName(appContext)
        val entry = buildString {
            appendLine("[${timestampNow()}] [$processName] $tag: $logMsg")
            if (throwable != null) {
                appendLine(formatStackTrace(throwable).take(4000).trimEnd())
            }
            appendLine()
        }
        appendToFile(appContext, logFileForProcess(appContext, processName), entry)

        if (isMainProcess(appContext)) {
            NehaAssistantState.log(tag, logMsg.take(220))
        }
    }

    fun recordHistoricalExitReasons(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val appContext = context.applicationContext
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastSeenTs = prefs.getLong(KEY_LAST_EXIT_TS, 0L)
            val exits = am.getHistoricalProcessExitReasons(appContext.packageName, 0, 12)
                .sortedBy { it.timestamp }

            var newestTs = lastSeenTs
            val sb = StringBuilder()

            for (info in exits) {
                if (info.timestamp <= lastSeenTs) continue
                newestTs = maxOf(newestTs, info.timestamp)
                val summary = summarizeExitInfo(info)
                sb.appendLine("[${formatTimestamp(info.timestamp)}] PROCESS_EXIT: $summary")
                if (isInterestingExit(info.reason)) {
                    NehaAssistantState.log("CrashHistory", summary.take(220))
                }
            }

            if (sb.isNotEmpty()) {
                appendToFile(appContext, MAIN_LOG_FILE, sb.toString() + "\n")
                prefs.edit().putLong(KEY_LAST_EXIT_TS, newestTs).apply()
            }
        }
    }

    fun readPersistedCrashLog(context: Context, maxChars: Int = 2400): String {
        val appContext = context.applicationContext
        val chunks = listOf(MAIN_LOG_FILE, KWS_LOG_FILE).mapNotNull { name ->
            val file = File(appContext.filesDir, name)
            if (!file.exists() || file.length() == 0L) return@mapNotNull null
            runCatching { file.readText().trim() }.getOrNull()?.takeIf { it.isNotBlank() }
        }
        if (chunks.isEmpty()) return ""
        return chunks.joinToString("\n---\n").takeLast(maxChars)
    }

    fun clearPersistedLogs(context: Context) {
        val appContext = context.applicationContext
        listOf(MAIN_LOG_FILE, KWS_LOG_FILE).forEach { name ->
            runCatching { File(appContext.filesDir, name).delete() }
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    fun summarizeExitInfo(info: ApplicationExitInfo): String {
        val reasonText = reasonName(info.reason)
        val desc = info.description?.takeIf { it.isNotBlank() } ?: "none"
        return "${info.processName} reason=$reasonText(${info.reason}) status=${info.status} desc=$desc"
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    fun reasonName(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        ApplicationExitInfo.REASON_CRASH -> "JAVA_CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "NATIVE_CRASH"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INIT_FAILURE"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        else -> "UNKNOWN"
    }

    private fun isInterestingExit(reason: Int): Boolean = when (reason) {
        ApplicationExitInfo.REASON_CRASH,
        ApplicationExitInfo.REASON_CRASH_NATIVE,
        ApplicationExitInfo.REASON_ANR,
        ApplicationExitInfo.REASON_LOW_MEMORY,
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> true
        else -> false
    }

    private fun logFileForProcess(context: Context, processName: String): String {
        return if (processName == context.packageName) MAIN_LOG_FILE else KWS_LOG_FILE
    }

    @Synchronized
    private fun appendToFile(context: Context, fileName: String, content: String) {
        runCatching {
            val file = File(context.filesDir, fileName)
            if (file.exists() && file.length() > MAX_LOG_BYTES) {
                val tail = file.readText().takeLast((MAX_LOG_BYTES / 2).toInt())
                file.writeText(tail)
            }
            file.appendText(content)
        }
    }

    private fun formatStackTrace(throwable: Throwable): String {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        return sw.toString()
    }

    private fun timestampNow(): String = formatTimestamp(System.currentTimeMillis())

    private fun formatTimestamp(millis: Long): String {
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(millis))
    }
}
