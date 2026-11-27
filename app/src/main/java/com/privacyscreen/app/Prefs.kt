package com.privacyscreen.app

import android.content.Context
import android.graphics.Color
import java.security.MessageDigest

object Prefs {
    const val NAME = "privacy_prefs"
    const val OPACITY = "opacity" // 10..95
    const val COLOR_NAME = "color_name"
    const val SHOW_BUBBLE = "show_bubble"
    const val SHAKE = "shake_enabled"
    const val PATTERN = "pattern" // None / Dots / Lines
    const val PEEK = "peek_mode"
    const val EDGE = "edge_darkening"
    const val STRIP_Y = "strip_y_fraction" // 0..1 center of peek strip
    const val PANIC_MODE = "panic_mode" // Black / Fake Updating / Fake Home / Cracked
    const val FLIP = "flip_to_hide"
    const val SHAKE_SENS = "shake_sensitivity" // Low / Med / High
    const val AUTO_APPS = "auto_apps_enabled"
    const val AUTO_SET = "auto_app_set" // StringSet of package names
    const val FACE = "face_detection"
    const val BOOT = "start_on_boot"
    const val BRIGHTNESS = "brightness_dip"
    const val SAVED_BRIGHTNESS = "saved_brightness"
    const val PIN_HASH = "pin_hash"
    const val PIN_SALT = "pin_salt"
    // My Profile snapshot
    const val MY_OPACITY = "my_opacity"
    const val MY_COLOR = "my_color"
    const val MY_PATTERN = "my_pattern"
    const val MY_PEEK = "my_peek"
    const val MY_EDGE = "my_edge"
    const val MY_EXISTS = "my_profile_exists"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun opacity(ctx: Context): Int = sp(ctx).getInt(OPACITY, 50).coerceIn(10, 95)
    fun colorName(ctx: Context): String = sp(ctx).getString(COLOR_NAME, "Black") ?: "Black"
    fun showBubble(ctx: Context): Boolean = sp(ctx).getBoolean(SHOW_BUBBLE, true)
    fun shakeEnabled(ctx: Context): Boolean = sp(ctx).getBoolean(SHAKE, true)
    fun pattern(ctx: Context): String = sp(ctx).getString(PATTERN, "None") ?: "None"
    fun peekMode(ctx: Context): Boolean = sp(ctx).getBoolean(PEEK, false)
    fun edgeDarkening(ctx: Context): Boolean = sp(ctx).getBoolean(EDGE, false)
    fun stripYFraction(ctx: Context): Float = sp(ctx).getFloat(STRIP_Y, 0.4f).coerceIn(0.05f, 0.95f)
    fun panicMode(ctx: Context): String = sp(ctx).getString(PANIC_MODE, "Black") ?: "Black"
    fun flipEnabled(ctx: Context): Boolean = sp(ctx).getBoolean(FLIP, false)
    fun shakeSensitivity(ctx: Context): String = sp(ctx).getString(SHAKE_SENS, "Med") ?: "Med"
    fun shakeThreshold(ctx: Context): Double = when (shakeSensitivity(ctx)) {
        "Low" -> 3.2; "High" -> 2.2; else -> 2.7
    }
    fun autoAppsEnabled(ctx: Context): Boolean = sp(ctx).getBoolean(AUTO_APPS, false)
    fun autoAppSet(ctx: Context): Set<String> = sp(ctx).getStringSet(AUTO_SET, emptySet()) ?: emptySet()
    fun faceEnabled(ctx: Context): Boolean = sp(ctx).getBoolean(FACE, false)
    fun bootEnabled(ctx: Context): Boolean = sp(ctx).getBoolean(BOOT, false)
    fun brightnessDip(ctx: Context): Boolean = sp(ctx).getBoolean(BRIGHTNESS, false)
    fun myProfileExists(ctx: Context): Boolean = sp(ctx).getBoolean(MY_EXISTS, false)

    fun baseColor(name: String): Int = when (name) {
        "Navy" -> Color.rgb(5, 10, 40)
        "Warm Brown" -> Color.rgb(45, 28, 14)
        else -> Color.BLACK
    }

    fun filterColor(ctx: Context): Int {
        val alpha = (opacity(ctx) * 255 / 100).coerceIn(0, 255)
        val base = baseColor(colorName(ctx))
        return Color.argb(alpha, Color.red(base), Color.green(base), Color.blue(base))
    }

    fun applyProfile(ctx: Context, opacity: Int, color: String, pattern: String, peek: Boolean) {
        sp(ctx).edit()
            .putInt(OPACITY, opacity).putString(COLOR_NAME, color)
            .putString(PATTERN, pattern).putBoolean(PEEK, peek)
            .apply()
    }

    fun saveMyProfile(ctx: Context) {
        sp(ctx).edit()
            .putInt(MY_OPACITY, opacity(ctx)).putString(MY_COLOR, colorName(ctx))
            .putString(MY_PATTERN, pattern(ctx)).putBoolean(MY_PEEK, peekMode(ctx))
            .putBoolean(MY_EDGE, edgeDarkening(ctx)).putBoolean(MY_EXISTS, true)
            .apply()
    }

    fun applyMyProfile(ctx: Context) {
        val s = sp(ctx)
        sp(ctx).edit()
            .putInt(OPACITY, s.getInt(MY_OPACITY, 50))
            .putString(COLOR_NAME, s.getString(MY_COLOR, "Black"))
            .putString(PATTERN, s.getString(MY_PATTERN, "None"))
            .putBoolean(PEEK, s.getBoolean(MY_PEEK, false))
            .putBoolean(EDGE, s.getBoolean(MY_EDGE, false))
            .apply()
    }

    // ---- PIN (salted SHA-256, never plaintext) ----
    fun pinIsSet(ctx: Context): Boolean = sp(ctx).getString(PIN_HASH, null) != null

    fun setPin(ctx: Context, pin: String) {
        val saltBytes = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }
        val salt = saltBytes.joinToString("") { "%02x".format(it) }
        sp(ctx).edit().putString(PIN_SALT, salt).putString(PIN_HASH, hashPin(salt, pin)).apply()
    }

    fun clearPin(ctx: Context) {
        sp(ctx).edit().remove(PIN_HASH).remove(PIN_SALT).apply()
    }

    fun verifyPin(ctx: Context, pin: String): Boolean {
        val salt = sp(ctx).getString(PIN_SALT, null) ?: return false
        val stored = sp(ctx).getString(PIN_HASH, null) ?: return false
        return hashPin(salt, pin) == stored
    }

    private fun hashPin(salt: String, pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}
