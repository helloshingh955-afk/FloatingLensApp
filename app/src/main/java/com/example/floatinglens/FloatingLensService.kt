package com.example.floatinglens

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

class FloatingLensService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var floatingIcon: ImageView
    private lateinit var closeView: TextView
    private lateinit var params: WindowManager.LayoutParams

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        setupViews()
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

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(1, notification)
            }
        }
    }

    private fun setupViews() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val metrics = resources.displayMetrics
        val screenWidth = metrics.widthPixels
        val screenHeight = metrics.heightPixels

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        // 1. Neeche wala Cross (X) button setup
        val closeSizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 56f, metrics).toInt()
        closeView = TextView(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            textSize = 22f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#CCFF3B30"))
            }
            visibility = View.GONE
        }

        val closeParams = WindowManager.LayoutParams(
            closeSizePx,
            closeSizePx,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 48f, metrics).toInt()
        }
        windowManager.addView(closeView, closeParams)

        // 2. Floating Lens Icon (Exact 0.8 x 0.8 cm)
        val sizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_MM, 8f, metrics).toInt()
        floatingIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_lens_custom)
            alpha = 0.92f
        }

        params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = screenWidth - sizePx
            y = (screenHeight / 2) - (sizePx / 2)
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        val closeZoneY = screenHeight - TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 140f, metrics)
        val closeZoneHalfWidth = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 80f, metrics)

        floatingIcon.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaX = (event.rawX - initialTouchX).toInt()
                    val deltaY = (event.rawY - initialTouchY).toInt()
                    if (abs(deltaX) > 10 || abs(deltaY) > 10) {
                        isDragging = true
                        closeView.visibility = View.VISIBLE
                        params.x = initialX + deltaX
                        params.y = initialY + deltaY
                        windowManager.updateViewLayout(floatingIcon, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    closeView.visibility = View.GONE
                    if (!isDragging) {
                        openGoogleLens()
                    } else {
                        val inCloseZone = event.rawY >= closeZoneY &&
                                abs(event.rawX - (screenWidth / 2f)) <= closeZoneHalfWidth
                        if (inCloseZone) {
                            stopSelf()
                        } else {
                            // Wapas right side me chipak jaayega
                            params.x = screenWidth - sizePx
                            windowManager.updateViewLayout(floatingIcon, params)
                        }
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
            try { windowManager.removeView(floatingIcon) } catch (_: Exception) {}
        }
        if (::closeView.isInitialized) {
            try { windowManager.removeView(closeView) } catch (_: Exception) {}
        }
    }
}
