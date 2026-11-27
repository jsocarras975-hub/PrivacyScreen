package com.privacyscreen.app

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saves the last crash / caught fatal error so Juan can copy it from the top of
 * MainActivity and send it to Bodhi. Stored in SharedPreferences (key crash_trace,
 * truncated) and as last_crash.txt in the app's external files dir.
 */
object CrashLog {
    const val KEY = "crash_trace"
    const val FILE_NAME = "last_crash.txt"
    private const val MAX = 6000

    fun format(t: Throwable): String {
        val sw = StringWriter()
        t.printStackTrace(PrintWriter(sw))
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val header = "Privacy Screen crash\nTime: $ts\nAndroid: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\nDevice: ${Build.MANUFACTURER} ${Build.MODEL}\nApp: 0.2.1 (3)\n\n"
        return (header + sw.toString()).take(MAX)
    }

    fun save(ctx: Context, t: Throwable) {
        try {
            val text = format(t)
            ctx.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
                .edit().putString(KEY, text).commit()
            try {
                val dir = ctx.getExternalFilesDir(null)
                if (dir != null) File(dir, FILE_NAME).writeText(text)
            } catch (_: Throwable) {}
        } catch (_: Throwable) {}
    }

    fun read(ctx: Context): String? = try {
        ctx.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE).getString(KEY, null)
    } catch (_: Throwable) { null }

    fun clear(ctx: Context) {
        try {
            ctx.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
                .edit().remove(KEY).apply()
            try {
                val dir = ctx.getExternalFilesDir(null)
                if (dir != null) File(dir, FILE_NAME).delete()
            } catch (_: Throwable) {}
        } catch (_: Throwable) {}
    }
}
