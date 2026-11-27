package com.privacyscreen.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.sqrt

class OverlayService : Service(), SensorEventListener {

    companion object {
        const val ACTION_START = "com.privacyscreen.app.START"
        const val ACTION_STOP = "com.privacyscreen.app.STOP"
        const val ACTION_PANIC = "com.privacyscreen.app.PANIC"
        const val ACTION_RESTORE = "com.privacyscreen.app.RESTORE"
        const val ACTION_REFRESH = "com.privacyscreen.app.REFRESH"
        const val CHANNEL_ID = "privacy_screen"
        const val NOTIF_ID = 42
        @Volatile var running = false
        @Volatile var panicActive = false
    }

    private lateinit var wm: WindowManager
    private var filterView: View? = null
    private var panicView: View? = null
    private var bubbleView: TextView? = null
    private var sensorManager: SensorManager? = null
    private var lastShakeMs = 0L
    private var lastBubbleTapMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { stopAll(); return START_NOT_STICKY }
            ACTION_PANIC -> { if (running) showPanic() }
            ACTION_RESTORE -> hidePanic()
            ACTION_REFRESH -> refresh()
            else -> startOverlay() // ACTION_START or null
        }
        return START_STICKY
    }

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        startForeground(NOTIF_ID, buildNotification())
        if (filterView == null) {
            val v = View(this)
            v.setBackgroundColor(Prefs.filterColor(this))
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            try { wm.addView(v, params); filterView = v } catch (e: Exception) { stopSelf(); return }
        } else {
            filterView?.setBackgroundColor(Prefs.filterColor(this))
        }
        running = true
        if (Prefs.showBubble(this)) showBubble() else hideBubble()
        registerShake()
        // Refresh notification (panic state may have changed)
        getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification())
    }

    private fun refresh() {
        if (!running) { startOverlay(); return }
        filterView?.setBackgroundColor(Prefs.filterColor(this))
        if (Prefs.showBubble(this)) showBubble() else hideBubble()
        registerShake()
    }

    private fun showBubble() {
        if (bubbleView != null) return
        val size = (56 * resources.displayMetrics.density).toInt()
        val tv = TextView(this).apply {
            text = "◉"
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(220, 20, 20, 30))
                setStroke(2, Color.argb(180, 255, 255, 255))
            }
        }
        val params = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 24; y = 200 }

        tv.setOnTouchListener(object : View.OnTouchListener {
            var startX = 0; var startY = 0; var touchX = 0f; var touchY = 0f; var moved = false
            var downMs = 0L
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x; startY = params.y
                        touchX = e.rawX; touchY = e.rawY; moved = false; downMs = System.currentTimeMillis()
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (e.rawX - touchX).toInt(); val dy = (e.rawY - touchY).toInt()
                        if (kotlin.math.abs(dx) > 8 || kotlin.math.abs(dy) > 8) moved = true
                        params.x = startX + dx; params.y = startY + dy
                        try { wm.updateViewLayout(v, params) } catch (_: Exception) {}
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        val dur = System.currentTimeMillis() - downMs
                        if (dur > 600 && !moved) { // long-press: stop service
                            stopAll(); return true
                        }
                        if (!moved) {
                            // Double-tap detection on bubble while panic is on also restores via toggle
                            if (panicActive) hidePanic() else showPanic()
                        }
                        return true
                    }
                }
                return false
            }
        })
        try { wm.addView(tv, params); bubbleView = tv } catch (_: Exception) {}
    }

    private fun hideBubble() {
        bubbleView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        bubbleView = null
    }

    fun showPanic() {
        if (panicView != null) { panicActive = true; return }
        if (!Settings.canDrawOverlays(this)) return
        val v = View(this)
        v.setBackgroundColor(Color.BLACK)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE
        )
        // Double-tap to restore; single tap does nothing
        var lastTap = 0L
        v.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_UP) {
                val now = System.currentTimeMillis()
                if (now - lastTap < 350) { hidePanic(); lastTap = 0L } else lastTap = now
            }
            true // intercept all touches
        }
        try { wm.addView(v, params); panicView = v; panicActive = true; vibrate() } catch (_: Exception) {}
        if (running) getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification())
    }

    private fun hidePanic() {
        panicView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        panicView = null; panicActive = false
        if (running) getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification())
    }

    private fun vibrate() {
        try {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
            else @Suppress("DEPRECATION") vib.vibrate(60)
        } catch (_: Exception) {}
    }

    private fun registerShake() {
        unregisterShake()
        if (!Prefs.shakeEnabled(this)) return
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        val accel = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel != null) sensorManager?.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI)
    }

    private fun unregisterShake() {
        try { sensorManager?.unregisterListener(this) } catch (_: Exception) {}
        sensorManager = null
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val x = event.values[0]; val y = event.values[1]; val z = event.values[2]
        val g = sqrt((x * x + y * y + z * z).toDouble()) / SensorManager.GRAVITY_EARTH
        if (g > 2.7) {
            val now = System.currentTimeMillis()
            if (now - lastShakeMs > 1000) {
                lastShakeMs = now
                if (!panicActive) showPanic()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun stopAll() {
        hidePanic()
        filterView?.let { try { wm.removeView(it) } catch (_: Exception) {} }; filterView = null
        hideBubble()
        unregisterShake()
        running = false; panicActive = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        hidePanic()
        filterView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        hideBubble(); unregisterShake()
        running = false; panicActive = false
        super.onDestroy()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL_ID, "Privacy Screen", NotificationManager.IMPORTANCE_LOW)
            ch.description = "Privacy Screen filter is running"
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
    }

    private fun pending(action: String, code: Int): PendingIntent {
        val i = Intent(this, OverlayService::class.java).setAction(action)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getService(this, code, i, flags)
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
                      else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder
            .setContentTitle("Privacy Screen")
            .setContentText(if (panicActive) "Screen hidden — double-tap screen or tap Restore" else "Privacy filter is on")
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, "Panic Hide", pending(ACTION_PANIC, 1))
            .addAction(0, "Restore", pending(ACTION_RESTORE, 2))
            .addAction(0, "Stop", pending(ACTION_STOP, 3))
            .build()
    }
}
