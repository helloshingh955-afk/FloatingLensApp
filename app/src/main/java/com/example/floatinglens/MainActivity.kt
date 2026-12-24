package com.example.floatinglens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast

class MainActivity : Activity() {

    private var permissionRequested = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        checkAndStart()
    }

    override fun onResume() {
        super.onResume()
        if (permissionRequested) {
            Handler(Looper.getMainLooper()).postDelayed({
                if (Settings.canDrawOverlays(this)) {
                    startFloatingService()
                }
                finish()
            }, 500)
        }
    }

    private fun checkAndStart() {
        if (Settings.canDrawOverlays(this)) {
            startFloatingService()
            finish()
        } else if (!permissionRequested) {
            permissionRequested = true
            Toast.makeText(this, "Floating Lens ko Allow karein", Toast.LENGTH_SHORT).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }
    }

    private fun startFloatingService() {
        val serviceIntent = Intent(this, FloatingLensService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
    }
}
