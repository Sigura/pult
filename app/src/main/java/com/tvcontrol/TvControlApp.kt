package com.tvcontrol

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo

class TvControlApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (CrashHandler.isCrashProcess()) return
        CrashHandler.install(this)
        logLastExit()
    }

    // An ANR, a native crash or a kill by the system never reaches the Java crash handler; this is the only trace of them.
    private fun logLastExit() {
        val exit = getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(packageName, 0, 5)
            // The :crash process exits normally after a crash; the main process holds the reason.
            .firstOrNull { it.processName == packageName } ?: return
        val reason = exitReasonName(exit.reason)
        val text = "last exit: $reason, ${exit.description ?: "no description"}"
        if (exit.reason in PROBLEMS) AppLog.error(text) else AppLog.info(text)
    }

    private companion object {
        val PROBLEMS = setOf(
            ApplicationExitInfo.REASON_ANR,
            ApplicationExitInfo.REASON_CRASH,
            ApplicationExitInfo.REASON_CRASH_NATIVE,
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
        )
    }
}

private fun exitReasonName(reason: Int) = when (reason) {
    ApplicationExitInfo.REASON_EXIT_SELF -> "exited itself"
    ApplicationExitInfo.REASON_SIGNALED -> "killed by a signal"
    ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
    ApplicationExitInfo.REASON_CRASH -> "crash"
    ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
    ApplicationExitInfo.REASON_ANR -> "ANR (not responding)"
    ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "start-up failure"
    ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission changed"
    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive resource use"
    ApplicationExitInfo.REASON_USER_REQUESTED -> "stopped by the user"
    ApplicationExitInfo.REASON_USER_STOPPED -> "user stopped"
    ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependency died"
    ApplicationExitInfo.REASON_OTHER -> "other"
    ApplicationExitInfo.REASON_FREEZER -> "frozen"
    ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "package state changed"
    ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "app updated"
    else -> "reason $reason"
}
