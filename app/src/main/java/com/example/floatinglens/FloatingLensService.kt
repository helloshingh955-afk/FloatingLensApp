package com.example.floatinglens

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.ImageView
import android.widget.Toast
import kotlin.math.abs

class FloatingLensService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var floatingIcon: ImageView
    private lateinit var params: WindowManager.LayoutParams

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        setupFloatingIcon()
    }

    private fun startForegroundNotification() {
        val channelId = "floating_lens_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Floating Lens Service",
                NotificationManager.IMPORTANCE_MIN
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)

            val notification = Notification.Builder(this, channelId)
                .setContentTitle("Floating Lens Active")
                .setSmallIcon(R.drawable.ic_lens_custom)
                .build()
            startForeground(1, notification)
        }
    }

    private fun setupFloatingIcon() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val sizePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_MM,
            8f,
            resources.displayMetrics
        ).toInt()

        floatingIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_lens_custom)
            alpha = 0.9f
        }

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = 0
            y = 0
        }

        var initialY = 0
        var initialTouchY = 0f
        var isDragging = false

        floatingIcon.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = params.y
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaY = (event.rawY - initialTouchY).toInt()
                    if (abs(deltaY) > 10) {
                        isDragging = true
                        params.y = initialY + deltaY
                        windowManager.updateViewLayout(floatingIcon, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        openGoogleLens()
                    }
                    true
                }
                else -> false
            }
        }

        windowManager.addView(floatingIcon, params)
    }

    private fun openGoogleLens() {
        try {
            val lensIntent = Intent(Intent.ACTION_VIEW, Uri.parse("googleapp://lens")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(lensIntent)
        } catch (e: Exception) {
            val fallbackIntent = packageManager.getLaunchIntentForPackage("com.google.ar.lens")
            if (fallbackIntent != null) {
                fallbackIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(fallbackIntent)
            } else {
                Toast.makeText(this, "Google Lens installed nahi hai", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::floatingIcon.isInitialized) {
            windowManager.removeView(floatingIcon)
        }
    }
}
