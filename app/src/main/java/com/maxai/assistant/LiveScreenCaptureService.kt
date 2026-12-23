package com.maxai.assistant

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Continuous on-device screen observation.
 *
 * Frames live only in memory. A tiny sampled thumbnail detects visual changes;
 * the newest compressed frame is optionally passed to the on-device vision model.
 * No screenshot is written to storage or uploaded.
 */
class LiveScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private val isProcessingFrame = AtomicBoolean(false)
    private var lastFrameAt = 0L
    private var resourcesReleased = false
    private val screenChangeDetector = ScreenChangeDetector()
    private var lastAutomaticAnalysisAt = 0L
    private var lastVisionCacheAt = 0L
    private var lastChangeStatusAt = 0L

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            releaseCaptureResources(stopProjection = false)
            isRunning = false
            latestText = ""
            latestCaptureAt = 0L
            latestVisionFrameJpeg = null
            latestVisionFrameAt = 0L
            lastVisionCacheAt = 0L
            latestVisionObservation = ""
            latestVisionObservationAt = 0L
            screenChangeDetector.reset()
            MaxOverlayService.updateLiveStatus("ЭКРАН LIVE · захват остановлен Android")
            stopSelf()
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (isRunning) return START_NOT_STICKY

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData = getResultData(intent)
        if (resultCode != Activity.RESULT_OK || resultData == null) {
            MaxOverlayService.updateLiveStatus("Не получено разрешение Android на захват экрана")
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }

            val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val activeProjection = manager.getMediaProjection(resultCode, resultData)
                ?: throw IllegalStateException("Android не создал сеанс захвата экрана")
            projection = activeProjection
            captureThread = HandlerThread("MaxAI-ScreenFrames").apply { start() }
            val frameHandler = Handler(captureThread!!.looper)
            captureHandler = frameHandler

            activeProjection.registerCallback(projectionCallback, frameHandler)
            startFrameCapture(activeProjection, frameHandler)
            isRunning = true
            MaxOverlayService.updateLiveStatus(
                if (ScreenOcr.isReady(this)) "ЭКРАН LIVE · OCR работает локально"
                else "ЭКРАН LIVE · установи OCR для распознавания текста"
            )
        } catch (error: Exception) {
            releaseCaptureResources(stopProjection = true)
            isRunning = false
            MaxOverlayService.updateLiveStatus("Не удалось включить наблюдение: ${error.message ?: "ошибка"}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun getResultData(intent: Intent?): Intent? {
        if (intent == null) return null
        return if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
    }

    private fun startFrameCapture(activeProjection: MediaProjection, frameHandler: Handler) {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)

        val sourceWidth = metrics.widthPixels.coerceAtLeast(1)
        val sourceHeight = metrics.heightPixels.coerceAtLeast(1)
        val scale = minOf(1f, MAX_CAPTURE_DIMENSION.toFloat() / maxOf(sourceWidth, sourceHeight))
        val width = (sourceWidth * scale).toInt().coerceAtLeast(1)
        val height = (sourceHeight * scale).toInt().coerceAtLeast(1)

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ source -> processLatestFrame(source) }, frameHandler)

        virtualDisplay = activeProjection.createVirtualDisplay(
            "MaxAI-LiveScreen",
            width,
            height,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            frameHandler
        ) ?: throw IllegalStateException("Не удалось создать виртуальный экран")
    }

    private fun processLatestFrame(reader: ImageReader) {
        val image = try { reader.acquireLatestImage() } catch (_: Exception) { null } ?: return
        try {
            val now = SystemClock.elapsedRealtime()
            if (now - lastFrameAt < FRAME_INTERVAL_MS) return
            if (!isProcessingFrame.compareAndSet(false, true)) return
            lastFrameAt = now

            val bitmap = imageToBitmap(image)
            if (bitmap == null) {
                isProcessingFrame.set(false)
                return
            }
            val change = screenChangeDetector.observe(bitmap)

            if (LocalModelStore.visionProjectorFile(applicationContext) != null) {
                val firstObservation = lastAutomaticAnalysisAt == 0L
                val analysisWindowOpen =
                    now - lastAutomaticAnalysisAt >= AUTO_ANALYSIS_INTERVAL_MS
                val analysisCandidate = firstObservation ||
                    (change?.isSignificant == true && analysisWindowOpen)
                val cacheDue = now - lastVisionCacheAt >= VISION_CACHE_INTERVAL_MS
                val frameJpeg = if (cacheDue || (analysisCandidate && analysisWindowOpen)) {
                    cacheVisionFrame(bitmap, now).also {
                        if (it != null) lastVisionCacheAt = now
                    }
                } else null
                val shouldAnalyze = frameJpeg != null &&
                    analysisCandidate && analysisWindowOpen &&
                    LocalModelStore.modelFile(applicationContext) != null

                if (shouldAnalyze) {
                    lastAutomaticAnalysisAt = now
                    MaxOverlayService.updateLiveStatus(
                        if (firstObservation) "ЭКРАН LIVE · выполняю первый визуальный обзор"
                        else "ЭКРАН LIVE · замечено изменение, анализирую"
                    )
                    val previousObservation = latestVisionObservation
                    LocalModelRuntime.analyzeLiveFrame(
                        applicationContext,
                        frameJpeg!!,
                        previousObservation
                    ) { observation ->
                        if (!isRunning) return@analyzeLiveFrame
                        if (observation.isNotBlank() && !observation.startsWith("Автоанализ:")) {
                            latestVisionObservation = observation.take(MAX_OBSERVATION_CHARS)
                            latestVisionObservationAt = SystemClock.elapsedRealtime()
                            MaxOverlayService.updateLiveStatus(
                                "MAX ЗАМЕТИЛ · " + latestVisionObservation.take(110)
                            )
                        } else {
                            MaxOverlayService.updateLiveStatus(observation.take(150))
                        }
                    }
                } else if (change?.isSignificant == true &&
                    now - lastChangeStatusAt >= CHANGE_STATUS_INTERVAL_MS
                ) {
                    lastChangeStatusAt = now
                    MaxOverlayService.updateLiveStatus("ЭКРАН LIVE · изменение обнаружено, жду окна анализа")
                }

                bitmap.recycle()
                isProcessingFrame.set(false)
                return
            }

            if (!ScreenOcr.isReady(applicationContext)) {
                val accessibleText = MaxAccessibilityService.instance?.readVisibleText().orEmpty()
                if (accessibleText.isNotBlank() && !accessibleText.startsWith("Нет доступа")) {
                    latestText = accessibleText
                    latestCaptureAt = now
                }
                isProcessingFrame.set(false)
                return
            }

            ScreenOcr.recognizeAsync(applicationContext, bitmap) { recognized ->
                if (isRunning && recognized.isNotBlank()) {
                    latestText = recognized.take(MAX_CONTEXT_CHARS)
                    latestCaptureAt = SystemClock.elapsedRealtime()
                    MaxOverlayService.updateLiveStatus("ЭКРАН LIVE · текст обновлён локально")
                }
                isProcessingFrame.set(false)
            }
        } catch (_: Exception) {
            isProcessingFrame.set(false)
        } finally {
            image.close()
        }
    }

    /**
     * Keep only the newest compressed frame in memory. It can be used by a user
     * request or a rate-limited change-triggered observation; no frame is persisted.
     */
    private fun cacheVisionFrame(source: Bitmap, capturedAt: Long): ByteArray? {
        if (LocalModelStore.visionProjectorFile(applicationContext) == null) return null
        val longest = maxOf(source.width, source.height)
        val scale = minOf(1f, 1024f / longest.toFloat())
        val frame = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                source,
                (source.width * scale).toInt().coerceAtLeast(1),
                (source.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else source
        try {
            val stream = ByteArrayOutputStream()
            if (!frame.compress(Bitmap.CompressFormat.JPEG, 68, stream)) return null
            val bytes = stream.toByteArray()
            if (bytes.isEmpty() || bytes.size > 2 * 1024 * 1024) return null
            latestVisionFrameJpeg = bytes
            latestVisionFrameAt = capturedAt
            return bytes
        } finally {
            if (frame !== source && !frame.isRecycled) frame.recycle()
        }
    }

    private fun imageToBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val pixelStride = plane.pixelStride
        if (pixelStride <= 0) return null
        val paddedWidth = plane.rowStride / pixelStride
        if (paddedWidth < image.width) return null

        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        return try {
            padded.copyPixelsFromBuffer(plane.buffer)
            if (paddedWidth == image.width) {
                padded
            } else {
                Bitmap.createBitmap(padded, 0, 0, image.width, image.height).also {
                    padded.recycle()
                }
            }
        } catch (error: Exception) {
            if (!padded.isRecycled) padded.recycle()
            throw error
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Max AI — наблюдение за экраном",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Показывает, что пользователь включил локальное распознавание экрана."
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            9410,
            Intent(this, LiveScreenCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Max AI наблюдает за экраном")
            .setContentText("Кадры распознаются локально на устройстве.")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Остановить", stopIntent)
            .build()
    }

    private fun releaseCaptureResources(stopProjection: Boolean) {
        if (resourcesReleased) return
        resourcesReleased = true
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { imageReader?.setOnImageAvailableListener(null, null) } catch (_: Exception) {}
        try { imageReader?.close() } catch (_: Exception) {}
        imageReader = null
        try { captureThread?.quitSafely() } catch (_: Exception) {}
        captureThread = null
        captureHandler = null
        val oldProjection = projection
        projection = null
        if (stopProjection) {
            try { oldProjection?.unregisterCallback(projectionCallback) } catch (_: Exception) {}
            try { oldProjection?.stop() } catch (_: Exception) {}
        }
    }

    override fun onDestroy() {
        releaseCaptureResources(stopProjection = true)
        isRunning = false
        latestText = ""
        latestCaptureAt = 0L
        latestVisionFrameJpeg = null
        latestVisionFrameAt = 0L
        lastVisionCacheAt = 0L
        latestVisionObservation = ""
        latestVisionObservationAt = 0L
        screenChangeDetector.reset()
        MaxOverlayService.updateLiveStatus("ЭКРАН LIVE · выключен")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val EXTRA_RESULT_CODE = "max_ai_projection_result_code"
        const val EXTRA_RESULT_DATA = "max_ai_projection_result_data"
        const val ACTION_STOP = "com.maxai.assistant.action.STOP_SCREEN_CAPTURE"

        private const val CHANNEL_ID = "max_ai_screen_capture"
        private const val NOTIFICATION_ID = 8402
        private const val MAX_CAPTURE_DIMENSION = 1280
        private const val FRAME_INTERVAL_MS = 800L
        private const val AUTO_ANALYSIS_INTERVAL_MS = 12_000L
        private const val VISION_CACHE_INTERVAL_MS = 2_000L
        private const val CHANGE_STATUS_INTERVAL_MS = 5_000L
        private const val MAX_CONTEXT_CHARS = 9_000
        private const val MAX_OBSERVATION_CHARS = 1_000

        @Volatile private var latestVisionFrameJpeg: ByteArray? = null
        @Volatile private var latestVisionFrameAt: Long = 0L
        @Volatile private var latestVisionObservation: String = ""
        @Volatile private var latestVisionObservationAt: Long = 0L

        @Volatile var isRunning: Boolean = false
            private set
        @Volatile private var latestText: String = ""
        @Volatile private var latestCaptureAt: Long = 0L

        fun latestVisionFrame(): ByteArray? {
            val age = SystemClock.elapsedRealtime() - latestVisionFrameAt
            if (age > 6_000L) return null
            return latestVisionFrameJpeg?.copyOf()
        }

        fun latestObservationContext(): String {
            val observation = latestVisionObservation
            if (observation.isBlank()) return ""
            val age = SystemClock.elapsedRealtime() - latestVisionObservationAt
            if (age > 90_000L) return ""
            return "Последнее локальное визуальное наблюдение Max AI (" +
                (age / 1000L).coerceAtLeast(0) + " сек. назад):\n" +
                observation.take(MAX_OBSERVATION_CHARS)
        }

        fun latestScreenText(): String {
            val text = latestText
            if (text.isBlank()) return ""
            val age = SystemClock.elapsedRealtime() - latestCaptureAt
            if (age > 15_000L) return ""
            return "ЖИВОЙ КОНТЕКСТ ЭКРАНА (локальное OCR, обновлён ${(age / 1000L).coerceAtLeast(0)} сек. назад):\n" +
                text.take(MAX_CONTEXT_CHARS)
        }

    }
}
