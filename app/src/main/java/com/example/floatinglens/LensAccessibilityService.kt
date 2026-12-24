package com.example.floatinglens

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

class LensAccessibilityService : AccessibilityService() {

    private lateinit var windowManager: WindowManager
    private var floatingIcon: ImageView? = null
    private var closeView: TextView? = null
    private lateinit var params: WindowManager.LayoutParams
    private val mainHandler = Handler(Looper.getMainLooper())

    private val showButtonReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (floatingIcon == null) {
                setupFloatingViews()
            } else {
                floatingIcon?.visibility = View.VISIBLE
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val filter = IntentFilter("com.example.floatinglens.SHOW_BUTTON")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(showButtonReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(showButtonReceiver, filter)
        }

        setupFloatingViews()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun setupFloatingViews() {
        if (floatingIcon != null) return

        val metrics = resources.displayMetrics
        val screenWidth = metrics.widthPixels
        val screenHeight = metrics.heightPixels
        val overlayType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY

        // 1. Neeche wala Cross (X) button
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
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 48f, metrics).toInt()
        }
        windowManager.addView(closeView, closeParams)

        // 2. Right-side 0.8 x 0.8 cm Floating Lens Icon
        val sizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_MM, 8f, metrics).toInt()
        floatingIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_lens_custom)
            alpha = 0.92f
        }

        params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType,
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

        floatingIcon?.setOnTouchListener { _, event ->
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
                        closeView?.visibility = View.VISIBLE
                        params.x = initialX + deltaX
                        params.y = initialY + deltaY
                        windowManager.updateViewLayout(floatingIcon, params)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    closeView?.visibility = View.GONE
                    if (!isDragging) {
                        captureAndOpenInLens()
                    } else {
                        val inCloseZone = event.rawY >= closeZoneY &&
                                abs(event.rawX - (screenWidth / 2f)) <= closeZoneHalfWidth
                        if (inCloseZone) {
                            floatingIcon?.visibility = View.GONE
                        } else {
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

    private fun captureAndOpenInLens() {
        // Screenshot me button na aaye, isliye 100ms ke liye hide karein
        floatingIcon?.visibility = View.INVISIBLE

        mainHandler.postDelayed({
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val hardwareBuffer = screenshot.hardwareBuffer
                        val colorSpace = screenshot.colorSpace
                        try {
                            val hwBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, colorSpace)
                            if (hwBitmap != null) {
                                val softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                hwBitmap.recycle()

                                val imageFile = File(cacheDir, "lens_capture.jpg")
                                FileOutputStream(imageFile).use { out ->
                                    softBitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                                }
                                softBitmap.recycle()

                                val uri = FileProvider.getUriForFile(
                                    this@LensAccessibilityService,
                                    "com.example.floatinglens.fileprovider",
                                    imageFile
                                )
                                openImageInGoogleLens(uri)
                            }
                        } catch (e: Exception) {
                            Toast.makeText(
                                this@LensAccessibilityService,
                                "Capture failed: ${e.message}",
                                Toast.LENGTH_SHORT
                            ).show()
                        } finally {
                            hardwareBuffer.close()
                            floatingIcon?.visibility = View.VISIBLE
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        floatingIcon?.visibility = View.VISIBLE
                        Toast.makeText(
                            this@LensAccessibilityService,
                            "Screenshot error: $errorCode",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            )
        }, 120)
    }

    private fun openImageInGoogleLens(uri: Uri) {
        val packagesToTry = listOf(
            "com.google.ar.lens",
            "com.google.android.googlequicksearchbox"
        )

        for (pkg in packagesToTry) {
            try {
                grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    setPackage(pkg)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
                return
            } catch (_: Exception) {
                // Next package try karein
            }
        }

        // Fallback chooser agar direct package na mile
        val fallback = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(fallback, "Open with Google Lens").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(chooser)
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(showButtonReceiver) } catch (_: Exception) {}
        floatingIcon?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        closeView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        floatingIcon = null
        closeView = null
    }
}
