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
import android.widget.TextView

class MaxOverlayService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var windowManager: WindowManager
    private var overlayView: View? = null
    private var promptInput: EditText? = null
    private var answerView: TextView? = null
    private var planControls: LinearLayout? = null
    private var runPlanButton: Button? = null
    private var expanded = false
    private var draft = ""
    private var pendingPlan: ActionPlan? = null
    private var planRunning = false
    private var liveStatusView: TextView? = null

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
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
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
                CHANNEL_ID, "Max AI — плавающая панель", NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Показывает, что пользователь включил плавающую панель Max AI."
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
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
        overlayView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        val root = if (expanded) createExpandedPanel() else createCollapsedPill()
        overlayView = root
        val flags = if (expanded) {
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else {
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        }
        val params = WindowManager.LayoutParams(
            if (expanded) dp(340) else dp(150),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(24)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        try { windowManager.addView(root, params) } catch (_: Exception) { stopSelf() }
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
                startLiveCaptureFromIsland()
            }
        }
    }

    private fun createExpandedPanel(): View {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedBackground(0xFFFBFCFE.toInt(), 0xFFE4E9F0.toInt(), 24f)
            elevation = dp(16).toFloat()
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "MAX AI"
            textSize = 18f
            setTextColor(0xFF151B26.toInt())
            letterSpacing = 0.08f
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        header.addView(smallButton("—") {
            draft = promptInput?.text?.toString().orEmpty()
            expanded = false
            stopService(Intent(this@MaxOverlayService, LiveScreenCaptureService::class.java))
            renderOverlay()
        })
        header.addView(smallButton("×") { stopSelf() })
        panel.addView(header)

        liveStatusView = TextView(this).apply {
            text = if (LiveScreenCaptureService.isRunning) "ЭКРАН LIVE · наблюдение активно" else "ЭКРАН: ожидание нажатия на остров"
            textSize = 11f
            setTextColor(0xFF087CFA.toInt())
            setPadding(0, dp(2), 0, dp(8))
        }
        panel.addView(liveStatusView)

        promptInput = EditText(this).apply {
            hint = "Спроси или опиши задачу…"
            setText(draft)
            setTextColor(0xFF202632.toInt())
            setHintTextColor(0xFF929BA7.toInt())
            textSize = 15f
            minLines = 2
            maxLines = 4
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = roundedBackground(0xFFF2F5F9.toInt(), 0xFFE5EAF1.toInt(), 14f)
        }
        panel.addView(promptInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) })

        panel.addView(TextView(this).apply {
            text = "Локальный режим · модель работает на телефоне"
            textSize = 11f
            setTextColor(0xFF778191.toInt())
            setPadding(0, dp(6), 0, dp(4))
        })

        val rowOne = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        rowOne.addView(smallButton("Голос") { launchSpeechCapture() },
            LinearLayout.LayoutParams(0, dp(42), 1f))
        rowOne.addView(smallButton("Спросить") {
            submitPrompt(promptInput?.text?.toString().orEmpty())
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        panel.addView(rowOne)

        val rowTwo = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        rowTwo.addView(smallButton("Задача") {
            createPlan(promptInput?.text?.toString().orEmpty())
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        rowTwo.addView(smallButton("Анализ экрана") { analyzeScreen() },
            LinearLayout.LayoutParams(0, dp(42), 1f))
        panel.addView(rowTwo)

        answerView = TextView(this).apply {
            text = "Готов к запросу."
            textSize = 13f
            setTextColor(0xFF303846.toInt())
            setPadding(0, dp(12), 0, dp(2))
            autoLinkMask = Linkify.WEB_URLS
            movementMethod = LinkMovementMethod.getInstance()
        }
        panel.addView(answerView, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        planControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        val runButton = smallButton("Выполнить план") { runPendingPlan() }
        runPlanButton = runButton
        planControls?.addView(runButton, LinearLayout.LayoutParams(0, dp(44), 1f))
        planControls?.addView(smallButton("Отмена") { cancelPendingPlan() },
            LinearLayout.LayoutParams(0, dp(44), 1f))
        panel.addView(planControls)

        panel.addView(TextView(this).apply {
            text = "План запускается только после твоего подтверждения. Платежи, покупки, отправка и удаление заблокированы."
            textSize = 10f
            setTextColor(0xFF7E8795.toInt())
            setPadding(0, dp(8), 0, 0)
        })
        return panel
    }

    private fun smallButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 12f
        setTextColor(0xFF2467B5.toInt())
        background = roundedBackground(0xFFEAF2FC.toInt(), 0xFFDCE7F5.toInt(), 15f)
        stateListAnimator = null
        setOnClickListener { action() }
    }

    private fun roundedBackground(color: Int, stroke: Int, radiusDp: Float) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp.toInt()).toFloat()
            setStroke(dp(1), stroke)
        }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun startLiveCaptureFromIsland() {
        if (LiveScreenCaptureService.isRunning) {
            updateLiveStatus("ЭКРАН LIVE · наблюдение уже активно")
            return
        }
        updateLiveStatus("Запрашиваю разрешение Android на просмотр экрана…")
        try {
            startActivity(Intent(this, ScreenCapturePermissionActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (error: Exception) {
            updateLiveStatus("Не удалось открыть запрос разрешения: ${error.message ?: "ошибка"}")
        }
    }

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
        pendingPlan = null
        planControls?.visibility = View.GONE
        draft = prompt

        val localService = MaxAccessibilityService.instance
        val isScreenRequest = listOf("что на экране", "проанализируй экран", "прочитай экран", "посмотри экран")
            .any { prompt.contains(it, ignoreCase = true) }
        if (isScreenRequest) {
            analyzeScreen(prompt)
            return
        }

        if (localService != null) {
            val localResult = localService.executeCommand(prompt)
            if (localResult != "Команда не распознана.") {
                answerView?.text = localResult
                return
            }
        }

        answerView?.text = "Загружаю локальную модель и формирую ответ…"
        val screenText = LiveScreenCaptureService.latestScreenText()
            .ifBlank { localService?.readVisibleText().orEmpty() }
        val liveFrame = LiveScreenCaptureService.latestVisionFrame()
        LocalModelRuntime.generate(this, prompt, screenText, imageJpeg = liveFrame) { text, _ ->
            mainHandler.post { answerView?.text = text }
        }
    }

    private fun analyzeScreen(request: String = "Проанализируй текущий экран: что отображается и что можно сделать?") {
        val liveContext = LiveScreenCaptureService.latestScreenText()
        val liveFrame = LiveScreenCaptureService.latestVisionFrame()
        val service = MaxAccessibilityService.instance
        if (liveFrame != null && LocalModelStore.visionProjectorFile(this) != null) {
            answerView?.text = "Анализирую последний кадр мультимодальной моделью…"
            LocalModelRuntime.generate(this, request, liveContext, imageJpeg = liveFrame) { text, _ ->
                mainHandler.post { answerView?.text = text }
            }
            return
        }
        if (liveContext.isBlank() && service == null) {
            answerView?.text = "Для разового анализа включи службу специальных возможностей, либо открой Dynamic Island и разреши непрерывный просмотр экрана."
            return
        }
        if (liveContext.isNotBlank()) {
            answerView?.text = "Анализирую последний кадр живого потока…"
            LocalModelRuntime.generate(this, request, liveContext) { text, _ ->
                mainHandler.post { answerView?.text = text }
            }
            return
        }
        if (LiveScreenCaptureService.isRunning) {
            val accessibleText = service?.readVisibleText().orEmpty()
            if (accessibleText.isNotBlank() && !accessibleText.startsWith("Нет доступа")) {
                LocalModelRuntime.generate(this, request, accessibleText) { text, _ ->
                    mainHandler.post { answerView?.text = text }
                }
            } else {
                answerView?.text = "Живой поток включён. Ожидаю первый результат локального OCR…"
            }
            return
        }
        answerView?.text = "Живой режим не включён. Для разового распознавания использую системный захват экрана…"
        service?.captureScreenText { screenText ->
            LocalModelRuntime.generate(this, request, screenText) { text, _ ->
                mainHandler.post { answerView?.text = text }
            }
        }
    }

    private fun createPlan(raw: String) {
        val task = raw.trim()
        if (task.isBlank()) {
            answerView?.text = "Опиши задачу, которую нужно выполнить."
            return
        }
        val service = MaxAccessibilityService.instance
        if (service == null) {
            answerView?.text = "Сначала включи службу Max AI в настройках специальных возможностей."
            return
        }

        pendingPlan = null
        planControls?.visibility = View.GONE
        runPlanButton?.isEnabled = true
        answerView?.text = "Локальная модель анализирует задачу и текущий экран…"
        val liveContext = LiveScreenCaptureService.latestScreenText()
        val startPlanning: (String) -> Unit = { screenText ->
            LocalModelRuntime.createPlan(this, task, screenText) { text, complete ->
                mainHandler.post {
                    answerView?.text = if (complete) {
                        try {
                            val plan = ActionPlanParser.parse(text)
                            pendingPlan = plan
                            runPlanButton?.isEnabled = plan.isExecutable
                            planControls?.visibility = if (plan.isExecutable) View.VISIBLE else View.GONE
                            plan.preview()
                        } catch (error: Exception) {
                            planControls?.visibility = View.GONE
                            "Не удалось подготовить безопасный план: ${error.message ?: "ошибка формата"}\\n\\nОтвет модели:\\n$text"
                        }
                    } else {
                        "Составляю план локально…\\n$text"
                    }
                }
            }
        }
        if (liveContext.isNotBlank()) {
            startPlanning(liveContext)
        } else if (LiveScreenCaptureService.isRunning) {
            val accessibleText = service.readVisibleText()
            if (accessibleText.isNotBlank() && !accessibleText.startsWith("Нет доступа")) {
                startPlanning(accessibleText)
            } else {
                answerView?.text = "Живой поток включён, ожидаю распознанный текст экрана. Повтори запрос через пару секунд."
            }
        } else {
            service.captureScreenText(startPlanning)
        }
    }

    private fun runPendingPlan() {
        val plan = pendingPlan ?: return
        if (planRunning) return
        val service = MaxAccessibilityService.instance
        if (service == null) {
            answerView?.text = "Служба специальных возможностей отключена."
            return
        }
        planRunning = true
        runPlanButton?.isEnabled = false
        ActionPlanRunner.execute(service, plan) { report, complete ->
            mainHandler.post {
                answerView?.text = report
                if (complete) {
                    planRunning = false
                    pendingPlan = null
                    planControls?.visibility = View.GONE
                }
            }
        }
    }

    private fun cancelPendingPlan() {
        pendingPlan = null
        planControls?.visibility = View.GONE
        answerView?.text = "План отменён. Ничего не выполнялось."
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
        overlayView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        overlayView = null
        stopService(Intent(this, LiveScreenCaptureService::class.java))
        if (current === this) current = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "max_ai_overlay"
        private const val NOTIFICATION_ID = 8401

        @Volatile private var current: MaxOverlayService? = null

        fun start(context: Context) {
            val intent = Intent(context, MaxOverlayService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun hideTemporarily() {
            current?.mainHandler?.post { current?.overlayView?.visibility = View.INVISIBLE }
        }

        fun restoreAfterCapture() {
            current?.mainHandler?.post { current?.overlayView?.visibility = View.VISIBLE }
        }

        fun updateLiveStatus(text: String) {
            current?.mainHandler?.post {
                current?.liveStatusView?.text = text
            }
        }

        fun deliverVoiceResult(text: String) {
            current?.acceptRecognizedSpeech(text)
        }
    }
}
