package com.privacyscreen.app

import android.content.Context
import android.graphics.Color

object Prefs {
    const val NAME = "privacy_prefs"
    const val OPACITY = "opacity" // 10..95
    const val COLOR_NAME = "color_name"
    const val SHOW_BUBBLE = "show_bubble"
    const val SHAKE = "shake_enabled"

    fun opacity(ctx: Context): Int =
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).getInt(OPACITY, 50).coerceIn(10, 95)

    fun colorName(ctx: Context): String =
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).getString(COLOR_NAME, "Black") ?: "Black"

    fun showBubble(ctx: Context): Boolean =
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).getBoolean(SHOW_BUBBLE, true)

    fun shakeEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE).getBoolean(SHAKE, true)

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
}
