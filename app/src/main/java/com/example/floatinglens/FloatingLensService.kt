package com.example.floatinglens

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ClipData
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

class FloatingLensService : Service() {

    private lateinit var windowManager: WindowManager
    private var floatingIcon: ImageView? = null
    private var closeView: TextView? = null
    private lateinit var params: WindowManager.LayoutParams

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null

    @Volatile private var captureRequested = false
    private var captureWidth = 0
    private var captureHeight = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        captureThread = HandlerThread("LensCaptureThread").apply { start() }
        captureHandler = Handler(captureThread!!.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()

        val resultCode = intent?.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra("DATA", Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra("DATA")
        }

        if (resultCode == Activity.RESULT_OK && data != null) {
            cleanupProjection()
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = mpm.getMediaProjection(resultCode, data)
            mediaProjection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    mainHandler.post { stopSelf() }
                }
            }, mainHandler)

            setupPersistentVirtualDisplay()

            if (floatingIcon == null) {
                setupViews()
            } else {
                restoreButton()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "floating_lens_capture"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Floating Lens Screen Capture",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

            val notification = Notification.Builder(this, channelId)
                .setContentTitle("Floating Lens Active")
                .setSmallIcon(R.drawable.ic_lens_custom)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else {
                startForeground(1, notification)
            }
        }
    }

    private fun setupPersistentVirtualDisplay() {
        val metrics = resources.displayMetrics
        captureWidth = metrics.widthPixels
        captureHeight = metrics.heightPixels
        val density = metrics.densityDpi

        imageReader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
        imageReader?.setOnImageAvailableListener({ reader ->
            val image = try {
                reader.acquireLatestImage()
            } catch (_: Exception) {
                null
            } ?: return@setOnImageAvailableListener

            if (!captureRequested) {
                image.close()
                return@setOnImageAvailableListener
            }

            captureRequested = false
            mainHandler.removeCallbacks(captureTimeoutRunnable)

            try {
                val plane = image.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * captureWidth

                val fullBitmap = Bitmap.createBitmap(
                    captureWidth + rowPadding / pixelStride,
                    captureHeight,
                    Bitmap.Config.ARGB_8888
                )
                fullBitmap.copyPixelsFromBuffer(buffer)
                val croppedBitmap = Bitmap.createBitmap(fullBitmap, 0, 0, captureWidth, captureHeight)
                fullBitmap.recycle()

                val file = File(cacheDir, "lens_capture.jpg")
                FileOutputStream(file).use { out ->
                    croppedBitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                }
                croppedBitmap.recycle()

                val uri = FileProvider.getUriForFile(
                    this,
                    "com.example.floatinglens.fileprovider",
                    file
                )
                mainHandler.post {
                    restoreButton()
                    openImageInGoogleLens(uri)
                }
            } catch (e: Exception) {
                mainHandler.post {
                    restoreButton()
                    Toast.makeText(this, "Capture error: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            } finally {
                image.close()
            }
        }, captureHandler)

        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "LensCaptureDisplay",
            captureWidth,
            captureHeight,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            captureHandler
        )
    }

    private fun restoreButton() {
        floatingIcon?.let {
            it.alpha = 0.92f
            it.visibility = View.VISIBLE
            try {
                windowManager.updateViewLayout(it, params)
            } catch (_: Exception) {}
        }
    }

    private val captureTimeoutRunnable = Runnable {
        if (captureRequested) {
            captureRequested = false
            restoreButton()
            Toast.makeText(this, "Capture retry karein", Toast.LENGTH_SHORT).show()
        }
    }

    private fun triggerCapture() {
        if (mediaProjection == null || virtualDisplay == null) {
            Toast.makeText(this, "App khol kar Start dabayein", Toast.LENGTH_SHORT).show()
            return
        }
        if (captureRequested) return

        // Pehle button transparent karke layout update karein taaki 100% naya frame aaye
        captureRequested = true
        floatingIcon?.let {
            it.alpha = 0f
            try {
                windowManager.updateViewLayout(it, params)
            } catch (_: Exception) {}
        }
        mainHandler.postDelayed(captureTimeoutRunnable, 2000)
    }

    private fun setupViews() {
        val metrics = resources.displayMetrics
        val screenWidth = metrics.widthPixels
        val screenHeight = metrics.heightPixels

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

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
                        triggerCapture()
                    } else {
                        val inCloseZone = event.rawY >= closeZoneY &&
                                abs(event.rawX - (screenWidth / 2f)) <= closeZoneHalfWidth
                        if (inCloseZone) {
                            stopSelf()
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

    private fun openImageInGoogleLens(uri: Uri) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("lens_capture", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val resolved = packageManager.queryIntentActivities(sendIntent, 0)
        val lensActivity = resolved.firstOrNull {
            it.activityInfo.packageName == "com.google.ar.lens"
        } ?: resolved.firstOrNull {
            it.activityInfo.packageName == "com.google.android.googlequicksearchbox" &&
                    it.activityInfo.name.contains("lens", ignoreCase = true)
        } ?: resolved.firstOrNull {
            it.activityInfo.packageName == "com.google.android.googlequicksearchbox"
        }

        if (lensActivity != null) {
            val pkg = lensActivity.activityInfo.packageName
            grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            sendIntent.setClassName(pkg, lensActivity.activityInfo.name)
            try {
                startActivity(sendIntent)
                return
            } catch (_: Exception) {}
        }

        try {
            startActivity(Intent.createChooser(sendIntent, "Open with Google Lens").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (_: Exception) {
            Toast.makeText(this, "Google Lens open nahi ho paya", Toast.LENGTH_SHORT).show()
        }
    }

    private fun cleanupProjection() {
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.close()
        imageReader = null
        mediaProjection?.stop()
        mediaProjection = null
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        cleanupProjection()
        captureThread?.quitSafely()
        captureThread = null
        floatingIcon?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        closeView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        floatingIcon = null
        closeView = null
    }
}
