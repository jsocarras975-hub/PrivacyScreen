package com.privacyscreen.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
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
    private var filterView: FilterView? = null
    private var filterAdded = false
    private var peekHandle: TextView? = null
    private var panicView: PanicView? = null
    private var bubbleView: TextView? = null
    private var sensorManager: SensorManager? = null
    private var lastShakeMs = 0L
    private var flipStartMs = 0L
    private var faceWatcher: FaceWatcher? = null
    private var savedBrightness: Int? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var autoPolling = false

    private val autoPollRunnable = object : Runnable {
        override fun run() {
            if (!running) { autoPolling = false; return }
            applyAutoVisibility()
            mainHandler.postDelayed(this, 1000)
        }
    }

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
            ACTION_RESTORE -> requestRestore()
            ACTION_REFRESH -> refresh()
            else -> startOverlay()
        }
        return START_STICKY
    }

    // ---------- lifecycle ----------

    private fun startOverlay() {
        try {
            startOverlayInner()
        } catch (t: Throwable) {
            CrashLog.save(this, t)
            try { stopSelf() } catch (_: Throwable) {}
        }
    }

    /** startForeground that can never kill the service: API 34 typed form first,
     *  then the classic form, then keep running without foreground status. */
    private fun startForegroundSafe() {
        val notif = try { buildNotification() } catch (t: Throwable) {
            CrashLog.save(this, t)
            minimalNotification()
        }
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                startForeground(NOTIF_ID, notif, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                return
            } catch (t: Throwable) { CrashLog.save(this, t) }
        }
        try {
            startForeground(NOTIF_ID, notif)
        } catch (t: Throwable) {
            CrashLog.save(this, t)
            // Continue without foreground status rather than dying.
        }
    }

    private fun minimalNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL_ID)
                      else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder
            .setContentTitle("Privacy Screen")
            .setContentText("Privacy filter is on")
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setOngoing(true)
            .build()
    }

    private fun startOverlayInner() {
        if (!Settings.canDrawOverlays(this)) { stopSelf(); return }
        startForegroundSafe()
        if (filterView == null) {
            filterView = FilterView(this)
            running = true
            applyBrightnessDip()
            ensureFilterVisibility()
        }
        running = true
        if (Prefs.showBubble(this)) showBubble() else hideBubble()
        registerSensors()
        startAutoPolling()
        startFaceWatcherIfEnabled()
        updatePeekHandle()
        notifyUpdate()
    }

    private fun refresh() {
        if (!running) { startOverlay(); return }
        filterView?.invalidate()
        if (Prefs.showBubble(this)) showBubble() else hideBubble()
        registerSensors()
        startAutoPolling()
        startFaceWatcherIfEnabled()
        updatePeekHandle()
        ensureFilterVisibility()
    }

    private fun stopAll() {
        hidePanic()
        removeFilter()
        hideBubble()
        hidePeekHandle()
        unregisterSensors()
        stopFaceWatcher()
        autoPolling = false
        mainHandler.removeCallbacks(autoPollRunnable)
        restoreBrightness()
        running = false; panicActive = false
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Throwable) {}
        stopSelf()
    }

    override fun onDestroy() {
        hidePanic()
        removeFilter()
        hideBubble(); hidePeekHandle(); unregisterSensors(); stopFaceWatcher()
        restoreBrightness()
        running = false; panicActive = false
        super.onDestroy()
    }

    // ---------- filter view / auto per-app ----------

    private fun addFilter() {
        val v = filterView ?: return
        if (filterAdded) return
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        try { wm.addView(v, params); filterAdded = true } catch (_: Exception) {}
        if (filterAdded && Prefs.peekMode(this)) showPeekHandle()
    }

    private fun removeFilter() {
        hidePeekHandle()
        if (filterAdded) {
            filterView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
            filterAdded = false
        }
    }

    private fun ensureFilterVisibility() {
        if (!Prefs.autoAppsEnabled(this)) { addFilter(); return }
        applyAutoVisibility()
    }

    private fun startAutoPolling() {
        if (Prefs.autoAppsEnabled(this) && !autoPolling) {
            autoPolling = true
            mainHandler.post(autoPollRunnable)
        }
    }

    private fun foregroundPackage(): String? {
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - 15_000, now)
            val ev = UsageEvents.Event()
            var fg: String? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                if (ev.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                    ev.eventType == UsageEvents.Event.ACTIVITY_RESUMED) fg = ev.packageName
            }
            fg
        } catch (_: Exception) { null }
    }

    private fun applyAutoVisibility() {
        if (!Prefs.autoAppsEnabled(this)) return
        val fg = foregroundPackage() ?: return
        if (fg == packageName) return // don't change state while user is in our app
        val chosen = Prefs.autoAppSet(this)
        if (fg in chosen) addFilter() else removeFilter()
    }

    // ---------- peek handle ----------

    private fun updatePeekHandle() {
        if (Prefs.peekMode(this) && filterAdded) showPeekHandle() else hidePeekHandle()
    }

    private fun showPeekHandle() {
        if (peekHandle != null) return
        val density = resources.displayMetrics.density
        val w = (26 * density).toInt(); val h = (72 * density).toInt()
        val tv = TextView(this).apply {
            text = "↕"
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = 12 * density
                setColor(Color.argb(200, 30, 30, 45))
            }
        }
        val screenH = resources.displayMetrics.heightPixels
        val params = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            y = (Prefs.stripYFraction(this@OverlayService) * screenH).toInt() - h / 2
        }
        tv.setOnTouchListener(object : View.OnTouchListener {
            var startY = 0; var touchY = 0f
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { startY = params.y; touchY = e.rawY; return true }
                    MotionEvent.ACTION_MOVE -> {
                        params.y = startY + (e.rawY - touchY).toInt()
                        try { wm.updateViewLayout(v, params) } catch (_: Exception) {}
                        val fv = filterView
                        if (fv != null) {
                            val center = params.y + h / 2f
                            val frac = (center / screenH).coerceIn(0.05f, 0.95f)
                            getSharedPreferences(Prefs.NAME, MODE_PRIVATE).edit().putFloat(Prefs.STRIP_Y, frac).apply()
                            fv.stripCenterY = frac * fv.height
                            fv.invalidate()
                        }
                        return true
                    }
                }
                return false
            }
        })
        try { wm.addView(tv, params); peekHandle = tv } catch (_: Exception) {}
    }

    private fun hidePeekHandle() {
        peekHandle?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        peekHandle = null
    }

    // ---------- bubble ----------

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
                        if (dur > 600 && !moved) { stopAll(); return true }
                        if (!moved) {
                            if (panicActive) requestRestore() else showPanic()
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

    // ---------- panic ----------

    fun showPanic() {
        if (panicView != null) { panicActive = true; return }
        if (!Settings.canDrawOverlays(this)) return
        val v = PanicView(this)
        v.onRestore = { hidePanic() }
        v.onWrongPin = { vibrate() }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE
        )
        try { wm.addView(v, params); panicView = v; panicActive = true; vibrate() } catch (_: Exception) {}
        notifyUpdate()
    }

    /** Restore path used by bubble + notification: honours the PIN pad when a PIN is set. */
    private fun requestRestore() {
        val pv = panicView ?: return
        if (Prefs.pinIsSet(this)) pv.startPinEntry() else hidePanic()
    }

    private fun hidePanic() {
        panicView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        panicView = null; panicActive = false
        notifyUpdate()
    }

    private fun vibrate() {
        try {
            val vib = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= 26) vib.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
            else @Suppress("DEPRECATION") vib.vibrate(60)
        } catch (_: Exception) {}
    }

    // ---------- sensors: shake + flip ----------

    private fun registerSensors() {
        try {
            unregisterSensors()
            if (!Prefs.shakeEnabled(this) && !Prefs.flipEnabled(this)) return
            sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
            val accel = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (accel != null) {
                try { sensorManager?.registerListener(this, accel, SensorManager.SENSOR_DELAY_UI) } catch (_: Throwable) {}
            }
        } catch (t: Throwable) {
            CrashLog.save(this, t)
            sensorManager = null
        }
    }

    private fun unregisterSensors() {
        try { sensorManager?.unregisterListener(this) } catch (_: Exception) {}
        sensorManager = null
        flipStartMs = 0L
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val x = event.values[0]; val y = event.values[1]; val z = event.values[2]
        val now = System.currentTimeMillis()
        if (Prefs.shakeEnabled(this)) {
            val g = sqrt((x * x + y * y + z * z).toDouble()) / SensorManager.GRAVITY_EARTH
            if (g > Prefs.shakeThreshold(this) && now - lastShakeMs > 1000) {
                lastShakeMs = now
                if (!panicActive) showPanic()
            }
        }
        if (Prefs.flipEnabled(this)) {
            if (z < -9f) {
                if (flipStartMs == 0L) flipStartMs = now
                else if (now - flipStartMs > 600 && !panicActive) { flipStartMs = 0L; showPanic() }
            } else flipStartMs = 0L
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // ---------- face detection ----------

    private fun startFaceWatcherIfEnabled() {
        if (Prefs.faceEnabled(this)) {
            if (faceWatcher == null) {
                try {
                    val fw = FaceWatcher(this) {
                        mainHandler.post { if (running && !panicActive) showPanic() }
                    }
                    faceWatcher = fw
                    fw.start()
                } catch (t: Throwable) {
                    CrashLog.save(this, t)
                    faceWatcher = null
                }
            }
        } else stopFaceWatcher()
    }

    private fun stopFaceWatcher() {
        try { faceWatcher?.stop() } catch (_: Exception) {}
        faceWatcher = null
    }

    // ---------- brightness dip ----------

    private fun applyBrightnessDip() {
        if (!Prefs.brightnessDip(this)) return
        try {
            if (!Settings.System.canWrite(this)) return
            val current = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            if (savedBrightness == null) {
                savedBrightness = current
                getSharedPreferences(Prefs.NAME, MODE_PRIVATE).edit().putInt(Prefs.SAVED_BRIGHTNESS, current).apply()
            }
            val dipped = (current * 0.3f).toInt().coerceIn(10, 255)
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, dipped)
        } catch (_: Exception) {}
    }

    private fun restoreBrightness() {
        try {
            val saved = savedBrightness
                ?: getSharedPreferences(Prefs.NAME, MODE_PRIVATE).getInt(Prefs.SAVED_BRIGHTNESS, -1).takeIf { it >= 0 }
            if (saved != null && Settings.System.canWrite(this)) {
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, saved)
            }
        } catch (_: Exception) {}
        savedBrightness = null
        getSharedPreferences(Prefs.NAME, MODE_PRIVATE).edit().remove(Prefs.SAVED_BRIGHTNESS).apply()
    }

    // ---------- notification ----------

    private fun notifyUpdate() {
        if (running) {
            try { getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, buildNotification()) } catch (_: Exception) {}
        }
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
