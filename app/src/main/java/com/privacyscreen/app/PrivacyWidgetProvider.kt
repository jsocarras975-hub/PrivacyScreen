package com.privacyscreen.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.RemoteViews

class PrivacyWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_TOGGLE = "com.privacyscreen.app.WIDGET_TOGGLE"

        fun refreshWidgets(ctx: Context) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, PrivacyWidgetProvider::class.java))
            for (id in ids) updateWidget(ctx, mgr, id)
        }

        fun updateWidget(ctx: Context, mgr: AppWidgetManager, id: Int) {
            val views = RemoteViews(ctx.packageName, R.layout.widget_privacy)
            val intent = Intent(ctx, PrivacyWidgetProvider::class.java).setAction(ACTION_TOGGLE)
            val pi = PendingIntent.getBroadcast(
                ctx, id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_toggle, pi)
            views.setTextViewText(
                R.id.widget_toggle,
                if (OverlayService.running) "Privacy: ON — tap to stop" else "Privacy: OFF — tap to start"
            )
            mgr.updateAppWidget(id, views)
        }
    }

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        for (id in ids) updateWidget(ctx, mgr, id)
    }

    override fun onReceive(ctx: Context, intent: Intent?) {
        super.onReceive(ctx, intent)
        if (intent?.action == ACTION_TOGGLE) {
            if (!Settings.canDrawOverlays(ctx)) {
                val open = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try { ctx.startActivity(open) } catch (_: Exception) {}
                return
            }
            if (OverlayService.running) {
                ctx.startService(Intent(ctx, OverlayService::class.java).setAction(OverlayService.ACTION_STOP))
            } else {
                val i = Intent(ctx, OverlayService::class.java).setAction(OverlayService.ACTION_START)
                try {
                    if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
                } catch (_: Exception) {}
            }
            refreshWidgets(ctx)
        }
    }
}
