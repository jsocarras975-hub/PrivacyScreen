package com.privacyscreen.app

import android.app.Application

/**
 * Installs a default uncaught-exception handler that records the crash with
 * CrashLog (file + SharedPreferences) and then delegates to the previous
 * handler, so normal Android crash behaviour continues afterwards.
 */
class PrivacyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try { CrashLog.save(this@PrivacyApp, throwable) } catch (_: Throwable) {}
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                android.os.Process.killProcess(android.os.Process.myPid())
                kotlin.system.exitProcess(10)
            }
        }
    }
}
