package com.maxai.assistant

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.View
import android.view.Gravity
import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private lateinit var promptInput: EditText
    private lateinit var resultView: TextView
    private var pendingImageJpeg: ByteArray? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
    }

    private fun buildScreen() {
        window.statusBarColor = 0xFFF4F6FA.toInt()
        window.navigationBarColor = 0xFFF4F6FA.toInt()
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(30))
            setBackgroundColor(0xFFF4F6FA.toInt())
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "M"
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            background = roundedPanel(0xFF087CFA.toInt(), 18)
            elevation = dp(3).toFloat()
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        val headerText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        headerText.addView(TextView(this).apply {
            text = "Max AI"
            textSize = 25f
            setTextColor(0xFF161A22.toInt())
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        })
        headerText.addView(TextView(this).apply {
            text = "Локальный интеллектуальный помощник"
            textSize = 12f
            setTextColor(0xFF778191.toInt())
        })
        header.addView(headerText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(TextView(this).apply {
            text = "ON-DEVICE"
            textSize = 10f
            letterSpacing = 0.06f
            setTextColor(0xFF137B50.toInt())
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = roundedPanel(0xFFE2F5EA.toInt(), 30)
        })
        page.addView(header, match())

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(19), dp(18), dp(19), dp(18))
            background = roundedPanel(0xFFFFFFFF.toInt(), 24)
            elevation = dp(2).toFloat()
        }
        hero.addView(TextView(this).apply {
            text = "Твой помощник. Прямо на устройстве."
            textSize = 21f
            setTextColor(0xFF171B23.toInt())
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        })
        hero.addView(TextView(this).apply {
            text = "Max AI использует локальную модель Qwen3-VL для текста и изображений. Интернет нужен только для поиска и загрузки файлов — облачный языковой ИИ не используется."
            textSize = 13f
            setTextColor(0xFF6D7786.toInt())
            setPadding(0, dp(8), 0, dp(12))
        })
        hero.addView(TextView(this).apply {
            text = "QWEN3-VL  ·  4B  ·  GGUF"
            textSize = 11f
            letterSpacing = 0.04f
            setTextColor(0xFF1768C5.toInt())
            setPadding(dp(10), dp(7), dp(10), dp(7))
            background = roundedPanel(0xFFEAF3FF.toInt(), 30)
        })
        page.addView(hero, marginTop(18))

        page.addView(sectionTitle("СОСТОЯНИЕ МОДЕЛИ"), marginTop(22))
        val modelCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedPanel(0xFFFFFFFF.toInt(), 20)
        }
        modelCard.addView(TextView(this).apply {
            text = LocalModelStore.status(this@MainActivity)
            textSize = 13f
            setTextColor(0xFF303846.toInt())
        })
        modelCard.addView(TextView(this).apply {
            text = ProcessMemoryGuard.usageLabel(this@MainActivity) +
                " · защитный порог около 4,5 ГБ; целевой предел — 5,0 ГБ. Это программная защита, не жёсткий лимит ОС."
            textSize = 11f
            setTextColor(0xFF818B99.toInt())
            setPadding(0, dp(8), 0, 0)
        })
        modelCard.addView(actionButton("Выбрать GGUF-модель") { chooseModel() }, marginTop(12))
        modelCard.addView(actionButton("Скачать Qwen3-VL 4B · текст + зрение") { confirmModelDownload() }, marginTop(8))
        modelCard.addView(actionButton("Установить OCR · русский + английский") { installOcrLanguages() }, marginTop(8))
        modelCard.addView(TextView(this).apply {
            text = ScreenOcr.status(this@MainActivity)
            textSize = 11f
            setTextColor(0xFF858F9D.toInt())
            setPadding(0, dp(10), 0, 0)
        })
        page.addView(modelCard, match())

        page.addView(sectionTitle("НЕПРЕРЫВНОЕ НАБЛЮДЕНИЕ"), marginTop(22))
        val liveCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedPanel(0xFFFFFFFF.toInt(), 20)
        }
        liveCard.addView(TextView(this).apply {
            text = if (LiveScreenCaptureService.isRunning) "●  ЭКРАН LIVE · активно" else "○  ЭКРАН LIVE · выключено"
            textSize = 14f
            setTextColor(if (LiveScreenCaptureService.isRunning) 0xFF168653.toInt() else 0xFF5F6A79.toInt())
        })
        liveCard.addView(TextView(this).apply {
            text = "Сравнение кадров — примерно раз в 0,8 секунды. Qwen3-VL анализирует первый кадр и заметные изменения, с паузой не менее 12 секунд между автозапусками. Кадры остаются в памяти устройства."
            textSize = 12f
            setTextColor(0xFF737E8D.toInt())
            setPadding(0, dp(7), 0, dp(12))
        })
        liveCard.addView(primaryButton("Запустить Max AI поверх приложений") { enableOverlayAndStart() }, match())
        liveCard.addView(actionButton("Остановить плавающую панель") {
            stopService(Intent(this, MaxOverlayService::class.java))
            resultView.text = "Плавающая панель остановлена."
        }, marginTop(8))
        liveCard.addView(actionButton("Настроить чтение текста экрана") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, marginTop(8))
        page.addView(liveCard, match())

        page.addView(sectionTitle("КОМАНДА ДЛЯ MAX AI"), marginTop(22))
        val commandCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = roundedPanel(0xFFFFFFFF.toInt(), 20)
        }
        promptInput = EditText(this).apply {
            hint = "Напиши вопрос или опиши задачу…"
            textSize = 15f
            setTextColor(0xFF202632.toInt())
            setHintTextColor(0xFF9AA3AF.toInt())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            minLines = 2
            maxLines = 5
            background = roundedPanel(0xFFF4F6F9.toInt(), 15).also {
                it.setStroke(dp(1), 0xFFE5E9EF.toInt())
            }
        }
        commandCard.addView(promptInput, match())
        val mediaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        mediaRow.addView(actionButton("Фото") { chooseImage() },
            LinearLayout.LayoutParams(0, dp(46), 1f).apply { rightMargin = dp(5) })
        mediaRow.addView(actionButton("Голос") { startVoiceInput() },
            LinearLayout.LayoutParams(0, dp(46), 1f).apply { leftMargin = dp(5) })
        commandCard.addView(mediaRow, marginTop(10))
        commandCard.addView(primaryButton("Спросить Max AI") { askAi() }, marginTop(8))
        commandCard.addView(actionButton("Спланировать задачу") { createActionPlan() }, marginTop(8))
        commandCard.addView(actionButton("Проанализировать экран") { analyzeScreen() }, marginTop(8))
        commandCard.addView(actionButton("Выполнить простую команду экрана") { runLocalCommand() }, marginTop(8))
        page.addView(commandCard, match())

        page.addView(sectionTitle("ОТВЕТ MAX AI"), marginTop(22))
        resultView = TextView(this).apply {
            text = "Готов к работе."
            textSize = 14f
            setTextColor(0xFF303846.toInt())
            setPadding(dp(16), dp(15), dp(16), dp(15))
            autoLinkMask = android.text.util.Linkify.WEB_URLS
            movementMethod = android.text.method.LinkMovementMethod.getInstance()
            background = roundedPanel(0xFFFFFFFF.toInt(), 20)
        }
        page.addView(resultView, match())

        page.addView(TextView(this).apply {
            text = "Разрешение Android на захват экрана запрашивается отдельно и может быть отозвано в любой момент. Голосовой ввод запускается только после нажатия кнопки. Автоматическое управление приложениями требует отдельного разрешения специальных возможностей."
            textSize = 11f
            setTextColor(0xFF929BA7.toInt())
            setPadding(dp(2), dp(16), dp(2), 0)
        }, match())

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setBackgroundColor(0xFFF4F6FA.toInt())
            addView(page)
        })
    }

    private fun sectionTitle(value: String, params: LinearLayout.LayoutParams = match()) =
        TextView(this).apply {
            text = value
            textSize = 11f
            letterSpacing = 0.10f
            setTextColor(0xFF818B99.toInt())
            setPadding(dp(2), dp(3), dp(2), dp(10))
            layoutParams = params
        }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
        isAllCaps = false
        textSize = 13f
        minHeight = dp(46)
        setPadding(dp(12), dp(7), dp(12), dp(7))
        setTextColor(0xFF2467B5.toInt())
        background = roundedPanel(0xFFEAF2FC.toInt(), 14)
        stateListAnimator = null
    }

    private fun primaryButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
        isAllCaps = false
        textSize = 14f
        minHeight = dp(50)
        setPadding(dp(14), dp(9), dp(14), dp(9))
        setTextColor(0xFFFFFFFF.toInt())
        background = roundedPanel(0xFF087CFA.toInt(), 15)
        elevation = dp(2).toFloat()
    }

    private fun roundedPanel(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun match() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun marginTop(topDp: Int = 8) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(topDp) }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun enableOverlayAndStart() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivityForResult(intent, REQUEST_OVERLAY)
            resultView.text = "Разреши Max AI отображаться поверх других приложений, затем вернись сюда."
            return
        }
        MaxOverlayService.start(this)
        resultView.text = "Плавающая панель запущена. Сверни приложение и нажми MAX AI сверху экрана."
    }

    @Deprecated("Compatibility with Android settings and speech recognizer activities")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_OVERLAY && Settings.canDrawOverlays(this)) {
            MaxOverlayService.start(this)
            resultView.text = "Разрешение получено. Плавающая панель запущена."
        } else if (requestCode == REQUEST_MODEL && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    resultView.text = "Копирую GGUF-модель во внутреннюю память…"
                    ioExecutor.execute {
                        try {
                            LocalModelStore.saveModel(this, uri)
                            runOnUiThread { resultView.text = LocalModelStore.status(this) }
                        } catch (e: Exception) {
                            runOnUiThread { resultView.text = "Не удалось сохранить модель: " + (e.message ?: "ошибка") }
                        }
                    }
                } catch (e: Exception) {
                    resultView.text = "Не удалось открыть GGUF-файл: " + (e.message ?: "ошибка")
                }
            }
        } else if (requestCode == REQUEST_IMAGE && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) {
                resultView.text = "Подготавливаю фотографию для локального анализа…"
                ioExecutor.execute {
                    try {
                        val encoded = encodeImageForVision(uri)
                        runOnUiThread {
                            if (!isFinishing) {
                                pendingImageJpeg = encoded
                                resultView.text = "Фото готово к анализу локальной моделью (${encoded.size / 1024} КБ). Напиши вопрос и нажми «Спросить Max AI»."
                            }
                        }
                    } catch (error: Exception) {
                        runOnUiThread { if (!isFinishing) resultView.text = "Не удалось подготовить фото: ${error.message ?: "ошибка"}" }
                    }
                }
            }
        } else if (requestCode == REQUEST_VOICE && resultCode == RESULT_OK) {
            val words = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!words.isNullOrBlank()) {
                promptInput.setText(words)
                askAi()
            }
        }
    }

    private fun chooseImage() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_IMAGE)
    }

    private fun encodeImageForVision(uri: Uri): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("Не удалось прочитать изображение.")

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1024) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.RGB_565 }
        val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IllegalArgumentException("Не удалось открыть выбранное фото.")
        return try {
            val output = ByteArrayOutputStream()
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 72, output)) {
                throw IllegalStateException("Не удалось сжать изображение.")
            }
            output.toByteArray().also {
                if (it.isEmpty() || it.size > 2 * 1024 * 1024) {
                    throw IllegalArgumentException("Фото слишком большое даже после сжатия.")
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun startVoiceInput() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Скажите запрос для Max AI")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            startActivityForResult(intent, REQUEST_VOICE)
        } catch (_: Exception) {
            resultView.text = "На устройстве не найдено приложение для распознавания речи."
        }
    }

    private fun confirmModelDownload() {
        AlertDialog.Builder(this)
            .setTitle("Скачать локальную модель?")
            .setMessage("Qwen3-VL 4B Q4_K_M и визуальный модуль занимают около 3 ГБ. Для загрузки нужно не менее 3,6 ГБ свободного места. Модель и визуальный модуль будут сохранены на устройстве и работать локально. Лучше использовать Wi-Fi.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Скачать") { _, _ ->
                resultView.text = "Подготовка загрузки модели…"
                ioExecutor.execute {
                    try {
                        ModelDownloader.downloadRecommended(this) { percent ->
                            runOnUiThread { if (!isFinishing) resultView.text = "Загрузка Qwen3-VL: $percent%" }
                        }
                        runOnUiThread { if (!isFinishing) resultView.text = "Модель загружена. " + LocalModelStore.status(this) }
                    } catch (e: Exception) {
                        runOnUiThread { if (!isFinishing) resultView.text = "Ошибка загрузки: " + (e.message ?: "ошибка сети") }
                    }
                }
            }
            .show()
    }
    private fun chooseModel() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent, REQUEST_MODEL)
    }

    private fun askAi() {
        val question = promptInput.text.toString().trim()
        if (question.isBlank()) {
            resultView.text = "Сначала напиши запрос."
            return
        }
        resultView.text = "Загружаю локальную модель и формирую ответ…"
        val screenText = LiveScreenCaptureService.latestScreenText()
            .ifBlank { MaxAccessibilityService.instance?.readVisibleText().orEmpty() }
        val image = pendingImageJpeg ?: LiveScreenCaptureService.latestVisionFrame()
        pendingImageJpeg = null
        LocalModelRuntime.generate(this, question, screenText, imageJpeg = image) { text, _ ->
            runOnUiThread { if (!isFinishing) resultView.text = text }
        }
    }

    private fun installOcrLanguages() {
        resultView.text = "Скачиваю локальные OCR-модели русского и английского…"
        ioExecutor.execute {
            try {
                ScreenOcr.downloadLanguageData(this) { status ->
                    runOnUiThread { if (!isFinishing) resultView.text = status }
                }
                runOnUiThread {
                    if (!isFinishing) resultView.text = "OCR установлен. " + ScreenOcr.status(this)
                }
            } catch (error: Exception) {
                runOnUiThread {
                    if (!isFinishing) resultView.text = "Ошибка установки OCR: ${error.message ?: "ошибка загрузки"}"
                }
            }
        }
    }

    private fun analyzeScreen() {
        val liveContext = LiveScreenCaptureService.latestScreenText()
        val liveFrame = LiveScreenCaptureService.latestVisionFrame()
        val service = MaxAccessibilityService.instance
        if (liveFrame != null && LocalModelStore.visionProjectorFile(this) != null) {
            resultView.text = "Анализирую последний кадр локальной мультимодальной моделью…"
            LocalModelRuntime.generate(
                this,
                "Подробно проанализируй текущий экран. Опиши содержимое, важные элементы, текст и доступные действия. Не выполняй действия.",
                liveContext,
                imageJpeg = liveFrame
            ) { answer, _ -> runOnUiThread { if (!isFinishing) resultView.text = answer } }
            return
        }
        if (liveContext.isBlank() && service == null) {
            resultView.text = "Для разового анализа включи службу специальных возможностей, либо открой Dynamic Island и разреши непрерывный просмотр экрана."
            return
        }
        if (liveContext.isNotBlank()) {
            resultView.text = "Анализирую последний кадр живого потока…"
            LocalModelRuntime.generate(
                this,
                "Подробно проанализируй текущий экран. Опиши содержимое, важные элементы, текст и доступные действия. Не выполняй действия.",
                liveContext
            ) { answer, _ ->
                runOnUiThread { if (!isFinishing) resultView.text = answer }
            }
            return
        }
        resultView.text = "Разовое OCR-распознавание доступно, когда живой поток ещё не включён…"
        service?.captureScreenText { screenText ->
            LocalModelRuntime.generate(
                this,
                "Подробно проанализируй текущий экран. Опиши содержимое, важные элементы, текст и доступные действия. Не выполняй действия.",
                screenText
            ) { answer, _ ->
                runOnUiThread { if (!isFinishing) resultView.text = answer }
            }
        }
    }

    private fun createActionPlan() {
        val task = promptInput.text.toString().trim()
        if (task.isBlank()) {
            resultView.text = "Сначала опиши задачу."
            return
        }
        val service = MaxAccessibilityService.instance
        if (service == null) {
            resultView.text = "Сначала включи службу Max AI в настройках специальных возможностей."
            return
        }
        resultView.text = "Модель анализирует задачу и экран…"
        service.captureScreenText { screenText ->
            LocalModelRuntime.createPlan(this, task, screenText) { raw, complete ->
                if (complete) {
                    runOnUiThread {
                        if (isFinishing) return@runOnUiThread
                        try {
                            val plan = ActionPlanParser.parse(raw)
                            val dialog = AlertDialog.Builder(this)
                                .setTitle("План Max AI")
                                .setMessage(plan.preview())
                                .setNegativeButton("Закрыть", null)
                            if (plan.isExecutable) {
                                dialog.setPositiveButton("Выполнить") { _, _ ->
                                    resultView.text = "Выполняю подтверждённый план…"
                                    ActionPlanRunner.execute(service, plan) { report, _ ->
                                        runOnUiThread { if (!isFinishing) resultView.text = report }
                                    }
                                }
                            }
                            dialog.show()
                        } catch (error: Exception) {
                            resultView.text = "Не удалось составить план: ${error.message ?: "ошибка формата"}"
                        }
                    }
                } else {
                    runOnUiThread { if (!isFinishing) resultView.text = "Составляю план локально…" }
                }
            }
        }
    }

    private fun runLocalCommand() {
        val command = promptInput.text.toString().trim()
        if (command.isBlank()) {
            resultView.text = "Введи команду."
            return
        }
        val service = MaxAccessibilityService.instance
        resultView.text = service?.executeCommand(command)
            ?: "Сначала включи службу Max AI в настройках специальных возможностей."
    }

    override fun onDestroy() {
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_OVERLAY = 710
        private const val REQUEST_VOICE = 711
        private const val REQUEST_MODEL = 712
        private const val REQUEST_IMAGE = 713
    }
}
