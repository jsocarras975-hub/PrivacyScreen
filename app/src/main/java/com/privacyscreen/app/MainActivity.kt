package com.privacyscreen.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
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
    private lateinit var opacityValueTv: TextView

    private fun prefs() = getSharedPreferences(Prefs.NAME, MODE_PRIVATE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
        }
        val scroll = ScrollView(this); scroll.addView(root)
        setContentView(scroll)

        root.addView(TextView(this).apply {
            text = "Privacy Screen"; textSize = 26f; setPadding(0, 0, 0, 16)
        })
        root.addView(TextView(this).apply {
            text = "A privacy filter that sits over every app. It dims and tints your screen so people next to you can't read it, and Panic Hide blacks the screen out instantly.\n\n" +
                "This app needs the \"Display over other apps\" permission — that's how the filter works. No root, no internet, nothing leaves your phone."
            textSize = 15f; setPadding(0, 0, 0, 24)
        })

        statusTv = TextView(this).apply { textSize = 15f; setPadding(0, 0, 0, 16) }
        root.addView(statusTv)

        root.addView(Button(this).apply {
            text = "Grant overlay permission"
            setOnClickListener {
                val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                startActivity(i)
            }
        })

        root.addView(TextView(this).apply {
            text = "Filter darkness"; textSize = 17f; setPadding(0, 32, 0, 8)
        })
        opacityValueTv = TextView(this).apply { textSize = 14f }
        root.addView(opacityValueTv)
        val seek = SeekBar(this).apply {
            max = 85 // 10..95
            progress = Prefs.opacity(this@MainActivity) - 10
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + 10
                    opacityValueTv.text = "$v%"
                    prefs().edit().putInt(Prefs.OPACITY, v).apply()
                    refreshService()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        opacityValueTv.text = "${Prefs.opacity(this)}%"
        root.addView(seek)

        root.addView(TextView(this).apply {
            text = "Filter colour"; textSize = 17f; setPadding(0, 24, 0, 8)
        })
        val group = RadioGroup(this)
        val colors = listOf("Black", "Navy", "Warm Brown")
        colors.forEach { c ->
            val rb = RadioButton(this).apply {
                text = c; id = c.hashCode()
                isChecked = Prefs.colorName(this@MainActivity) == c
                setOnClickListener {
                    prefs().edit().putString(Prefs.COLOR_NAME, c).apply()
                    refreshService()
                }
            }
            group.addView(rb)
        }
        root.addView(group)

        val bubbleSwitch = Switch(this).apply {
            text = "Show floating bubble (tap bubble = panic hide, long-press = stop)"
            isChecked = Prefs.showBubble(this@MainActivity)
            setPadding(0, 24, 0, 0)
            setOnCheckedChangeListener { _, on ->
                prefs().edit().putBoolean(Prefs.SHOW_BUBBLE, on).apply(); refreshService()
            }
        }
        root.addView(bubbleSwitch)

        val shakeSwitch = Switch(this).apply {
            text = "Shake to hide"
            isChecked = Prefs.shakeEnabled(this@MainActivity)
            setPadding(0, 16, 0, 0)
            setOnCheckedChangeListener { _, on ->
                prefs().edit().putBoolean(Prefs.SHAKE, on).apply(); refreshService()
            }
        }
        root.addView(shakeSwitch)

        root.addView(Button(this).apply {
            text = "Start Privacy Filter"
            setPadding(0, 32, 0, 0)
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Grant overlay permission first", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                startServiceCompat(Intent(this@MainActivity, OverlayService::class.java).setAction(OverlayService.ACTION_START))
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
            }
        })

        root.addView(TextView(this).apply {
            text = "\nHow to get it back: while hidden, DOUBLE-TAP the black screen, tap Restore in the notification, or tap the floating bubble.\n\n" +
                "Tip: add the Privacy Screen tile to Quick Settings (swipe down twice → edit tiles) to toggle the filter in one tap.\n\n" +
                "Known limits: the overlay can't cover some secure system dialogs, and Panic Hide is an overlay — it hides the screen, it doesn't lock the phone."
            textSize = 13f; gravity = Gravity.START
        })
    }

    private fun startServiceCompat(i: Intent) {
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
    }

    private fun refreshService() {
        if (OverlayService.running) {
            startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_REFRESH))
        }
    }

    override fun onResume() {
        super.onResume()
        val granted = Settings.canDrawOverlays(this)
        statusTv.text = if (granted) "Overlay permission: GRANTED ✓" else "Overlay permission: NOT granted yet"
    }
}
