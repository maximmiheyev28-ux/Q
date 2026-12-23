package com.maxai.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.provider.Settings
import android.text.method.LinkMovementMethod
import android.text.util.Linkify
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import java.util.concurrent.Executors

class MaxOverlayService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var windowManager: WindowManager
    private var overlayView: View? = null
    private var promptInput: EditText? = null
    private var answerView: TextView? = null
    private var webSearchSwitch: Switch? = null
    private var expanded = false
    private var draft = ""\n    // Short-lived conversation context; cleared when the overlay service stops.\n    private val conversation = mutableListOf<ChatTurn>()

    override fun onCreate() {
        super.onCreate()
        current = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            showBubble()
        } catch (_: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_NOT_STICKY
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Max AI — плавающая панель",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Показывает, что пользователь включил плавающую панель Max AI."
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Max AI активен")
            .setContentText("Нажми плавающую панель, чтобы дать команду.")
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()
    }

    private fun showBubble() {
        expanded = false
        renderOverlay()
    }

    private fun renderOverlay() {
        overlayView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }

        val root = if (expanded) createExpandedPanel() else createCollapsedPill()
        overlayView = root
        val flags = if (expanded) {
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else {
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        }

        val params = WindowManager.LayoutParams(
            if (expanded) dp(326) else dp(150),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(24)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        try {
            windowManager.addView(root, params)
        } catch (_: Exception) {
            stopSelf()
        }
    }

    private fun createCollapsedPill(): View {
        return TextView(this).apply {
            text = "●  MAX AI   ·   открыть"
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = roundedBackground(0xFF080B12.toInt(), 0xFF53647D.toInt(), 36f)
            elevation = dp(12).toFloat()
            setOnClickListener {
                expanded = true
                renderOverlay()
            }
        }
    }

    private fun createExpandedPanel(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedBackground(0xFF0B101B.toInt(), 0xFF3B4D68.toInt(), 24f)
            elevation = dp(16).toFloat()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "MAX AI"
            textSize = 18f
            setTextColor(0xFF7DD3FC.toInt())
            letterSpacing = 0.08f
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        header.addView(smallButton("—") {
            draft = promptInput?.text?.toString().orEmpty()
            expanded = false
            renderOverlay()
        })
        header.addView(smallButton("×") { stopSelf() })
        panel.addView(header)

        promptInput = EditText(this).apply {
            hint = "Спроси что-нибудь или дай команду…"
            setText(draft)
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF8391A8.toInt())
            textSize = 15f
            minLines = 2
            maxLines = 4
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setBackgroundColor(0xFF1A2638.toInt())
        }
        panel.addView(promptInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        webSearchSwitch = Switch(this).apply {
            text = "Искать информацию в интернете"
            setTextColor(0xFFD8E1EF.toInt())
            isChecked = true
        }
        panel.addView(webSearchSwitch, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(4) })

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        actions.addView(smallButton("Голос") { launchSpeechCapture() },
            LinearLayout.LayoutParams(0, dp(44), 1f))
        actions.addView(smallButton("Отправить") {
            submitPrompt(promptInput?.text?.toString().orEmpty())
        }, LinearLayout.LayoutParams(0, dp(44), 1f))
        panel.addView(actions)

        answerView = TextView(this).apply {
            text = "Готов к запросу."
            textSize = 13f
            setTextColor(0xFFE2EAF6.toInt())
            setPadding(0, dp(12), 0, dp(2))
            autoLinkMask = Linkify.WEB_URLS
            movementMethod = LinkMovementMethod.getInstance()
        }
        panel.addView(answerView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        panel.addView(TextView(this).apply {
            text = "Голос включается только после нажатия кнопки. Действия на экране подтверждаются отдельными командами пользователя."
            textSize = 10f
            setTextColor(0xFF8594AB.toInt())
            setPadding(0, dp(8), 0, 0)
        })
        return panel
    }

    private fun smallButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 12f
        setTextColor(Color.WHITE)
        setBackgroundColor(0xFF263B59.toInt())
        setOnClickListener { action() }
    }

    private fun roundedBackground(color: Int, stroke: Int, radiusDp: Float) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp.toInt()).toFloat()
            setStroke(dp(1), stroke)
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun launchSpeechCapture() {
        try {
            startActivity(Intent(this, SpeechCaptureActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (_: Exception) {
            answerView?.text = "Не удалось открыть системное распознавание речи."
        }
    }

    private fun submitPrompt(raw: String) {
        val prompt = raw.trim()
        if (prompt.isBlank()) {
            answerView?.text = "Сначала введи запрос."
            return
        }
        draft = prompt

        val localService = MaxAccessibilityService.instance
        if (localService != null) {
            val localResult = localService.executeCommand(prompt)
            if (!localResult.startsWith("Не распознал команду")) {
                answerView?.text = localResult
                return
            }
        }

        val key = SecureApiKeyStore.load(this)
        if (key.isNullOrBlank()) {
            answerView?.text = "Открой Max AI и сохрани Gemini API key. Ключ хранится зашифрованно."
            return
        }

        val useSearch = webSearchSwitch?.isChecked ?: true
        answerView?.text = if (useSearch) "Ищу в интернете и формирую ответ…" else "Формирую ответ…"
        val screenText = localService?.readVisibleText().orEmpty()

        worker.execute {
            val result = try {
                GeminiClient.ask(key, prompt, screenText, useSearch).displayText
            } catch (e: Exception) {
                "Ошибка: " + (e.message ?: "не удалось связаться с ИИ")
            }
            mainHandler.post {
                answerView?.text = result
                answerView?.autoLinkMask = Linkify.WEB_URLS
            }
        }
    }

    fun acceptRecognizedSpeech(text: String) {
        if (!expanded) {
            expanded = true
            renderOverlay()
        }
        draft = text
        promptInput?.setText(text)
        submitPrompt(text)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        overlayView?.let {
            try { windowManager.removeView(it) } catch (_: Exception) {}
        }
        overlayView = null
        if (current === this) current = null
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "max_ai_overlay"
        private const val NOTIFICATION_ID = 8401

        @Volatile private var current: MaxOverlayService? = null

        fun start(context: Context) {
            val intent = Intent(context, MaxOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun deliverVoiceResult(text: String) {
            current?.acceptRecognizedSpeech(text)
        }
    }
}
