package com.tvcontrol

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.util.Log
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import kotlin.system.exitProcess

/**
 * Writes an uncaught exception to a file and shows it in [CrashActivity], which runs in the
 * `:crash` process. When Android blocks that start (app in the background), the next launch
 * of [MainActivity] shows it.
 */
object CrashHandler {
    private const val TAG = "tvcontrol"
    private const val PENDING = "crash_pending.txt"
    private const val LAST = "last_crash.txt"
    private const val LOG_TAIL = 60

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            try {
                Log.e(TAG, "uncaught exception in ${thread.name}", e)
                // Synchronous on purpose: the process dies right after this.
                File(app.filesDir, PENDING).writeText(report(thread, e))
                app.startActivity(
                    Intent(app, CrashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                )
            } catch (t: Throwable) {
                Log.e(TAG, "crash report failed", t)
                previous?.uncaughtException(thread, e)
                return@setDefaultUncaughtExceptionHandler
            }
            Process.killProcess(Process.myPid())
            exitProcess(10)
        }
    }

    fun isCrashProcess() = Application.getProcessName().endsWith(":crash")

    fun hasPending(context: Context) = File(context.filesDir, PENDING).exists()

    /** The newest report, marked as seen; null if there is none or it can't be read. */
    fun takeReport(context: Context): String? {
        val pending = File(context.filesDir, PENDING)
        val last = File(context.filesDir, LAST)
        return try {
            if (pending.exists()) {
                last.delete()
                if (!pending.renameTo(last)) {
                    pending.copyTo(last, overwrite = true)
                    pending.delete()
                }
            }
            if (last.exists()) last.readText() else null
        } catch (e: IOException) {
            Log.e(TAG, "reading the crash report failed", e)
            null
        }
    }

    // The :crash process starts with an empty AppLog, so the log tail goes into the report here.
    private fun report(thread: Thread, e: Throwable) = buildString {
        appendLine("TV Control ${BuildConfig.VERSION_NAME} (${BuildConfig.BUILD_TYPE})")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Time: ${DateFormat.getDateTimeInstance().format(Date())}")
        appendLine("Thread: ${thread.name}")
        appendLine()
        appendLine(e.stackTraceToString())
        appendLine("Last $LOG_TAIL log events, oldest first:")
        AppLog.events.value.take(LOG_TAIL).asReversed().forEach { appendLine(it.toString()) }
    }
}
