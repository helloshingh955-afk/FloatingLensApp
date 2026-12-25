package com.example.floatinglens

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var statusText: TextView
    private lateinit var overlayBtn: Button
    private lateinit var startBtn: Button
    private lateinit var stopBtn: Button

    companion object {
        private const val REQ_SCREEN_CAPTURE = 1001
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(60, 120, 60, 60)
        }

        val title = TextView(this).apply {
            text = "Floating Lens OCR"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 30)
        }

        statusText = TextView(this).apply {
            textSize = 15f
            setPadding(0, 0, 0, 50)
        }

        overlayBtn = Button(this).apply {
            text = "1. Allow Overlay Permission"
            setOnClickListener {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }

        startBtn = Button(this).apply {
            text = "2. Start Floating Lens"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Pehle Step 1 allow karein", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                } else {
                    mpm.createScreenCaptureIntent()
                }
                startActivityForResult(captureIntent, REQ_SCREEN_CAPTURE)
            }
        }

        stopBtn = Button(this).apply {
            text = "Stop Floating Lens"
            setOnClickListener {
                stopService(Intent(this@MainActivity, FloatingLensService::class.java))
                Toast.makeText(this@MainActivity, "Floating Lens band ho gaya", Toast.LENGTH_SHORT).show()
            }
        }

        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            setMargins(0, 16, 0, 16)
        }

        layout.addView(title)
        layout.addView(statusText)
        layout.addView(overlayBtn, lp)
        layout.addView(startBtn, lp)
        layout.addView(stopBtn, lp)

        setContentView(layout)
        updateUI()
    }

    override fun onResume() {
        super.onResume()
        updateUI()
    }

    private fun updateUI() {
        val hasOverlay = Settings.canDrawOverlays(this)
        if (hasOverlay) {
            statusText.text = "Overlay Permission: ALLOWED ✓\nAb 'Start Floating Lens' dabayein aur 'Start now' tap karein."
            statusText.setTextColor(Color.parseColor("#2E7D32"))
            overlayBtn.isEnabled = false
            startBtn.isEnabled = true
        } else {
            statusText.text = "Overlay Permission: PENDING ✗\nPehle Step 1 par tap karke allow karein."
            statusText.setTextColor(Color.parseColor("#C62828"))
            overlayBtn.isEnabled = true
            startBtn.isEnabled = false
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_SCREEN_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                val serviceIntent = Intent(this, FloatingLensService::class.java).apply {
                    putExtra("RESULT_CODE", resultCode)
                    putExtra("DATA", data)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }
                moveTaskToBack(true)
            } else {
                Toast.makeText(this, "Screen Capture allow nahi hua", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
