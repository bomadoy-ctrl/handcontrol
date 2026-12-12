package com.handcontrol.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.util.concurrent.Executors
import kotlin.math.abs

class TrackerService : LifecycleService() {
    private val executor = Executors.newSingleThreadExecutor()
    private var landmarker: HandLandmarker? = null
    private val hist = ArrayList<Triple<Long, Float, Float>>()
    private var last = 0L

    override fun onCreate() {
        super.onCreate()
        val ch = "hc"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(ch, "HandControl", NotificationManager.IMPORTANCE_LOW)
        )
        val n = NotificationCompat.Builder(this, ch)
            .setContentTitle("HandControl ishlayapti")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        } else {
            startForeground(1, n)
        }
        val opts = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
            .setNumHands(1)
            .build()
        landmarker = HandLandmarker.createFromOptions(this, opts)
        startCamera()
    }

    private fun startCamera() {
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            val provider = f.get()
            val analysis = ImageAnalysis.Builder()
                .setTargetResolution(Size(320, 240))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            analysis.setAnalyzer(executor) { img -> analyze(img) }
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyze(img: ImageProxy) {
        try {
            val bmp = img.toBitmap()
            val res = landmarker?.detect(
                BitmapImageBuilder(bmp).build(),
                ImageProcessingOptions.builder()
                    .setRotationDegrees(img.imageInfo.rotationDegrees)
                    .build()
            )
            val hands = res?.landmarks()
            if (hands != null && hands.isNotEmpty()) {
                val p = hands[0][9]
                track(p.x(), p.y())
            } else {
                hist.clear()
            }
        } catch (e: Exception) {
        } finally {
            img.close()
        }
    }

    private fun track(x: Float, y: Float) {
        val now = System.currentTimeMillis()
        hist.add(Triple(now, x, y))
        while (hist.isNotEmpty() && now - hist[0].first > 500) hist.removeAt(0)
        if (now - last < 1200 || hist.size < 3) return
        val dx = x - hist[0].second
        val dy = y - hist[0].third
        val t = 0.25f
        if (abs(dx) < t && abs(dy) < t) return
        val dir = if (abs(dy) > abs(dx)) {
            if (dy < 0) "up" else "down"
        } else {
            if (dx < 0) "right" else "left"
        }
        last = now
        hist.clear()
        SwipeService.instance?.swipe(dir)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onDestroy() {
        landmarker?.close()
        executor.shutdown()
        super.onDestroy()
    }
}
