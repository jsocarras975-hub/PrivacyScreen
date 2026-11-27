package com.privacyscreen.app

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.view.View
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var statusTv: TextView
    private lateinit var usageStatusTv: TextView
    private lateinit var opacityValueTv: TextView
    private lateinit var opacitySeek: SeekBar
    private lateinit var colorGroup: RadioGroup
    private lateinit var patternGroup: RadioGroup
    private lateinit var panicGroup: RadioGroup

    private fun prefs() = getSharedPreferences(Prefs.NAME, MODE_PRIVATE)

    private fun header(root: LinearLayout, text: String) {
        root.addView(TextView(this).apply {
            this.text = text; textSize = 19f; setPadding(0, 36, 0, 8)
        })
    }

    private fun radioGroupFor(options: List<String>, current: String, onPick: (String) -> Unit): RadioGroup {
        val g = RadioGroup(this)
        options.forEach { opt ->
            g.addView(RadioButton(this).apply {
                text = opt; id = opt.hashCode()
                isChecked = current == opt
                setOnClickListener { onPick(opt) }
            })
        }
        return g
    }

    private fun switchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit): Switch =
        Switch(this).apply {
            this.text = text; isChecked = checked; setPadding(0, 14, 0, 0)
            setOnCheckedChangeListener { _, on -> onChange(on) }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            buildUi()
        } catch (t: Throwable) {
            CrashLog.save(this, t)
            try {
                Toast.makeText(this, "Privacy Screen hit an error: ${t.message}", Toast.LENGTH_LONG).show()
            } catch (_: Throwable) {}
            try {
                setContentView(TextView(this).apply {
                    text = "Something went wrong starting Privacy Screen:\n\n${t.message}\n\nThe error was saved — reopen the app and use 'Copy crash log' at the top of the screen to send it to Bodhi."
                    textSize = 15f
                    setPadding(48, 48, 48, 48)
                })
            } catch (_: Throwable) {}
        }
    }

    private fun buildUi() {
        // Notifications permission (Android 13+): a denial must never block the filter.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            try { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1002) } catch (_: Exception) {}
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }
        val scroll = ScrollView(this); scroll.addView(root)
        setContentView(scroll)

        showCrashLogIfAny(root)

        root.addView(TextView(this).apply {
            text = "Privacy Screen"; textSize = 26f; setPadding(0, 0, 0, 16)
        })
        root.addView(TextView(this).apply {
            text = "A privacy filter that sits over every app, plus Panic Hide, per-app auto-on, profiles, peek strip, and second-face detection. No root. Camera frames (if you enable face detection) are processed on-device only — never stored or sent anywhere."
            textSize = 15f; setPadding(0, 0, 0, 24)
        })

        // ---- Permission ----
        header(root, "Permission")
        statusTv = TextView(this).apply { textSize = 15f; setPadding(0, 0, 0, 12) }
        root.addView(statusTv)
        root.addView(Button(this).apply {
            text = "Grant overlay permission"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
        })

        // ---- Filter ----
        header(root, "Filter")
        opacityValueTv = TextView(this).apply { textSize = 14f }
        root.addView(opacityValueTv)
        opacitySeek = SeekBar(this).apply {
            max = 85
            progress = Prefs.opacity(this@MainActivity) - 10
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + 10
                    opacityValueTv.text = "Darkness: $v%"
                    prefs().edit().putInt(Prefs.OPACITY, v).apply()
                    refreshService()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        opacityValueTv.text = "Darkness: ${Prefs.opacity(this)}%"
        root.addView(opacitySeek)

        root.addView(TextView(this).apply { text = "Colour"; textSize = 15f; setPadding(0, 16, 0, 4) })
        colorGroup = radioGroupFor(listOf("Black", "Navy", "Warm Brown"), Prefs.colorName(this)) { c ->
            prefs().edit().putString(Prefs.COLOR_NAME, c).apply(); refreshService()
        }
        root.addView(colorGroup)

        root.addView(TextView(this).apply { text = "Pattern overlay"; textSize = 15f; setPadding(0, 16, 0, 4) })
        patternGroup = radioGroupFor(listOf("None", "Dots", "Lines"), Prefs.pattern(this)) { p ->
            prefs().edit().putString(Prefs.PATTERN, p).apply(); refreshService()
        }
        root.addView(patternGroup)

        root.addView(switchRow("Peek strip mode (clear reading band, drag the ↕ handle)", Prefs.peekMode(this)) { on ->
            prefs().edit().putBoolean(Prefs.PEEK, on).apply(); refreshService()
        })
        root.addView(switchRow("Edge darkening (darker at the edges)", Prefs.edgeDarkening(this)) { on ->
            prefs().edit().putBoolean(Prefs.EDGE, on).apply(); refreshService()
        })
        root.addView(switchRow("Show floating bubble (tap = panic, long-press = stop)", Prefs.showBubble(this)) { on ->
            prefs().edit().putBoolean(Prefs.SHOW_BUBBLE, on).apply(); refreshService()
        })
        root.addView(switchRow("Brightness dip (also lower screen brightness while filter runs)", Prefs.brightnessDip(this)) { on ->
            if (on && !Settings.System.canWrite(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                Toast.makeText(this, "Allow 'Modify system settings', then toggle again", Toast.LENGTH_LONG).show()
            }
            prefs().edit().putBoolean(Prefs.BRIGHTNESS, on).apply(); refreshService()
        })

        // ---- Profiles ----
        header(root, "Profiles")
        val profileRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun profileButton(label: String, op: Int, color: String, pattern: String, peek: Boolean) =
            Button(this).apply {
                text = label
                setOnClickListener {
                    Prefs.applyProfile(this@MainActivity, op, color, pattern, peek)
                    syncFilterControls()
                    refreshService()
                    Toast.makeText(this@MainActivity, "$label profile applied", Toast.LENGTH_SHORT).show()
                }
            }
        profileRow.addView(profileButton("Banking", 90, "Black", "None", false))
        profileRow.addView(profileButton("Public", 70, "Black", "Dots", false))
        profileRow.addView(profileButton("Night", 40, "Warm Brown", "None", false))
        root.addView(profileRow)
        val myRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        myRow.addView(Button(this).apply {
            text = "Save as My Profile"
            setOnClickListener {
                Prefs.saveMyProfile(this@MainActivity)
                Toast.makeText(this@MainActivity, "Saved current settings as My Profile", Toast.LENGTH_SHORT).show()
            }
        })
        myRow.addView(Button(this).apply {
            text = "Apply My Profile"
            setOnClickListener {
                if (!Prefs.myProfileExists(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "No My Profile saved yet", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                Prefs.applyMyProfile(this@MainActivity)
                syncFilterControls()
                refreshService()
                Toast.makeText(this@MainActivity, "My Profile applied", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(myRow)

        // ---- Panic ----
        header(root, "Panic Hide")
        root.addView(TextView(this).apply { text = "Panic screen style"; textSize = 15f; setPadding(0, 4, 0, 4) })
        panicGroup = radioGroupFor(listOf("Black", "Fake Updating", "Fake Home", "Cracked"), Prefs.panicMode(this)) { m ->
            prefs().edit().putString(Prefs.PANIC_MODE, m).apply()
        }
        root.addView(panicGroup)

        root.addView(switchRow("Shake to hide", Prefs.shakeEnabled(this)) { on ->
            prefs().edit().putBoolean(Prefs.SHAKE, on).apply(); refreshService()
        })
        root.addView(TextView(this).apply { text = "Shake sensitivity"; textSize = 15f; setPadding(0, 12, 0, 4) })
        root.addView(radioGroupFor(listOf("Low", "Med", "High"), Prefs.shakeSensitivity(this)) { s ->
            prefs().edit().putString(Prefs.SHAKE_SENS, s).apply(); refreshService()
        })
        root.addView(switchRow("Flip to hide (turn phone face-down)", Prefs.flipEnabled(this)) { on ->
            prefs().edit().putBoolean(Prefs.FLIP, on).apply(); refreshService()
        })

        // PIN
        root.addView(TextView(this).apply {
            text = "Restore PIN (optional, 4 digits). Stored only as a salted hash."
            textSize = 15f; setPadding(0, 20, 0, 4)
        })
        val pinInput = EditText(this).apply {
            hint = "4-digit PIN"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        root.addView(pinInput)
        val pinRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pinRow.addView(Button(this).apply {
            text = "Set PIN"
            setOnClickListener {
                val pin = pinInput.text.toString()
                if (pin.length != 4 || !pin.all { it.isDigit() }) {
                    Toast.makeText(this@MainActivity, "PIN must be exactly 4 digits", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                Prefs.setPin(this@MainActivity, pin)
                pinInput.text.clear()
                Toast.makeText(this@MainActivity, "PIN set — restoring from panic will ask for it", Toast.LENGTH_SHORT).show()
            }
        })
        pinRow.addView(Button(this).apply {
            text = "Clear PIN"
            setOnClickListener {
                Prefs.clearPin(this@MainActivity)
                Toast.makeText(this@MainActivity, "PIN cleared", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(pinRow)

        // ---- Anti-peep ----
        header(root, "Anti-peep")
        root.addView(switchRow("Second-face auto-hide (front camera, on-device face detection)", Prefs.faceEnabled(this)) { on ->
            if (on && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.CAMERA), 1001)
            }
            prefs().edit().putBoolean(Prefs.FACE, on).apply(); refreshService()
        })

        // ---- Per-app auto-on ----
        header(root, "Per-app auto-on")
        usageStatusTv = TextView(this).apply { textSize = 14f; setPadding(0, 0, 0, 8) }
        root.addView(usageStatusTv)
        root.addView(Button(this).apply {
            text = "Open Usage Access settings"
            setOnClickListener {
                try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                catch (_: Exception) { Toast.makeText(this@MainActivity, "Usage Access settings not available", Toast.LENGTH_SHORT).show() }
            }
        })
        root.addView(switchRow("Auto-on for chosen apps below", Prefs.autoAppsEnabled(this)) { on ->
            prefs().edit().putBoolean(Prefs.AUTO_APPS, on).apply(); refreshService()
        })
        root.addView(TextView(this).apply {
            text = "While auto-on is enabled it decides when the filter shows: on for the apps you tick, off for everything else."
            textSize = 13f; setPadding(0, 8, 0, 8)
        })
        val chosen = Prefs.autoAppSet(this).toMutableSet()
        val appsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(appsContainer)
        Thread {
            val pm = packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = try { pm.queryIntentActivities(launcherIntent, 0) } catch (_: Exception) { emptyList() }
            val apps = resolved.mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == packageName) return@mapNotNull null
                val label = try { ri.loadLabel(pm).toString() } catch (_: Exception) { pkg }
                label to pkg
            }.distinctBy { it.second }.sortedBy { it.first.lowercase() }.take(300)
            runOnUiThread {
                apps.forEach { (label, pkg) ->
                    appsContainer.addView(CheckBox(this@MainActivity).apply {
                        text = "$label  ($pkg)"
                        isChecked = pkg in chosen
                        setOnCheckedChangeListener { _, checked ->
                            val set = Prefs.autoAppSet(this@MainActivity).toMutableSet()
                            if (checked) set.add(pkg) else set.remove(pkg)
                            prefs().edit().putStringSet(Prefs.AUTO_SET, set).apply()
                        }
                    })
                }
                if (apps.isEmpty()) appsContainer.addView(TextView(this@MainActivity).apply { text = "No launchable apps found." })
            }
        }.start()

        // ---- General ----
        header(root, "General")
        root.addView(switchRow("Start on boot", Prefs.bootEnabled(this)) { on ->
            prefs().edit().putBoolean(Prefs.BOOT, on).apply()
        })
        root.addView(TextView(this).apply {
            text = "Tip: long-press your home screen → Widgets → Privacy Screen, for a one-tap on/off widget. The Quick Settings tile still works too."
            textSize = 13f; setPadding(0, 12, 0, 0)
        })

        // ---- Run controls ----
        header(root, "Run")
        root.addView(Button(this).apply {
            text = "Start Privacy Filter"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Grant overlay permission first", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                startServiceCompat(Intent(this@MainActivity, OverlayService::class.java).setAction(OverlayService.ACTION_START))
                PrivacyWidgetProvider.refreshWidgets(this@MainActivity)
                Toast.makeText(this@MainActivity, "Privacy filter on", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(Button(this).apply {
            text = "Panic Hide Now"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Grant overlay permission first", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                startServiceCompat(Intent(this@MainActivity, OverlayService::class.java).setAction(OverlayService.ACTION_START))
                startServiceCompat(Intent(this@MainActivity, OverlayService::class.java).setAction(OverlayService.ACTION_PANIC))
            }
        })
        root.addView(Button(this).apply {
            text = "Stop"
            setOnClickListener {
                startService(Intent(this@MainActivity, OverlayService::class.java).setAction(OverlayService.ACTION_STOP))
                PrivacyWidgetProvider.refreshWidgets(this@MainActivity)
            }
        })

        root.addView(TextView(this).apply {
            text = "\nHow to get it back: while hidden, DOUBLE-TAP the screen (enter your PIN if you set one), tap Restore in the notification, or tap the floating bubble.\n\n" +
                "Known limits: the overlay can't cover some secure system dialogs or the lock screen, and Panic Hide hides the screen — it doesn't lock the phone."
            textSize = 13f
        })
    }

    private fun showCrashLogIfAny(root: LinearLayout) {
        val trace = try { CrashLog.read(this) } catch (_: Throwable) { null } ?: return
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 24)
        }
        box.addView(TextView(this).apply {
            text = "⚠ Last crash — tap Copy and send it to Bodhi"
            textSize = 17f
            setTextColor(Color.rgb(176, 0, 32))
            setPadding(0, 0, 0, 8)
        })
        val traceTv = TextView(this).apply {
            text = trace
            textSize = 11f
            setTextColor(Color.rgb(120, 0, 20))
            setTextIsSelectable(true)
        }
        val inner = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (260 * resources.displayMetrics.density).toInt()
            )
        }
        inner.addView(traceTv)
        box.addView(inner)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Button(this).apply {
            text = "Copy crash log"
            setOnClickListener {
                try {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("Privacy Screen crash log", trace))
                    Toast.makeText(this@MainActivity, "Crash log copied — paste it to Bodhi", Toast.LENGTH_SHORT).show()
                } catch (_: Throwable) {}
            }
        })
        row.addView(Button(this).apply {
            text = "Clear crash log"
            setOnClickListener {
                CrashLog.clear(this@MainActivity)
                box.visibility = View.GONE
                Toast.makeText(this@MainActivity, "Crash log cleared", Toast.LENGTH_SHORT).show()
            }
        })
        box.addView(row)
        root.addView(box)
    }

    private fun syncFilterControls() {
        opacitySeek.progress = Prefs.opacity(this) - 10
        opacityValueTv.text = "Darkness: ${Prefs.opacity(this)}%"
        checkRadio(colorGroup, Prefs.colorName(this))
        checkRadio(patternGroup, Prefs.pattern(this))
    }

    private fun checkRadio(group: RadioGroup, value: String) {
        for (i in 0 until group.childCount) {
            val rb = group.getChildAt(i) as? RadioButton ?: continue
            rb.isChecked = rb.text.toString() == value
        }
    }

    private fun usageAccessGranted(): Boolean {
        return try {
            val ops = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= 29) {
                ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
            } else {
                @Suppress("DEPRECATION")
                ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) { false }
    }

    private fun startServiceCompat(i: Intent) {
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
        } catch (t: Throwable) {
            // Android 12+ can refuse background foreground-service starts.
            CrashLog.save(this, t)
            Toast.makeText(this, "Could not start the filter: ${t.message}. Tap Start Privacy Filter while the app is open.", Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshService() {
        if (OverlayService.running) {
            try {
                startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_REFRESH))
            } catch (_: Throwable) {}
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            val granted = Settings.canDrawOverlays(this)
            if (::statusTv.isInitialized) {
                statusTv.text = if (granted) "Overlay permission: GRANTED ✓" else "Overlay permission: NOT granted yet"
            }
            if (::usageStatusTv.isInitialized) {
                usageStatusTv.text = "Usage Access (needed for per-app auto-on): " +
                    if (usageAccessGranted()) "GRANTED ✓" else "NOT granted yet"
            }
        } catch (_: Throwable) {}
    }
}
