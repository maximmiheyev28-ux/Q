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
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(26), dp(22), dp(26))
            setBackgroundColor(0xFF090D16.toInt())
        }

        page.addView(TextView(this).apply {
            text = "MAX AI"
            textSize = 31f
            setTextColor(0xFFF4F7FF.toInt())
            letterSpacing = 0.08f
        }, match())

        page.addView(TextView(this).apply {
            text = "Твой помощник поверх приложений. При нажатии на плавающий остров Max AI запросит доступ и начнёт непрерывно распознавать экран локально."
            textSize = 14f
            setTextColor(0xFFB4C0D4.toInt())
            setPadding(0, dp(8), 0, dp(18))
        }, match())

        page.addView(sectionTitle("Локальная модель"), match())
        page.addView(TextView(this).apply {
            text = LocalModelStore.status(this@MainActivity)
            textSize = 13f
            setTextColor(0xFFB4C0D4.toInt())
            setPadding(0, dp(4), 0, dp(8))
        }, match())
        page.addView(actionButton("Выбрать GGUF-модель") { chooseModel() }, marginTop())
        page.addView(actionButton("Скачать Qwen3-VL 4B · текст + зрение") { confirmModelDownload() }, marginTop())
        page.addView(actionButton("Установить OCR · русский + английский") { installOcrLanguages() }, marginTop())
        page.addView(TextView(this).apply {
            text = ScreenOcr.status(this@MainActivity)
            textSize = 12f
            setTextColor(0xFF8F9DB3.toInt())
            setPadding(0, dp(6), 0, dp(10))
        }, match())
        page.addView(TextView(this).apply {
            text = ProcessMemoryGuard.usageLabel(this@MainActivity) + " · защитная остановка при приближении к лимиту 4,5 ГиБ."
            textSize = 12f
            setTextColor(0xFF8F9DB3.toInt())
            setPadding(0, dp(4), 0, dp(8))
        }, match())
        page.addView(TextView(this).apply {
            text = "Модель хранится отдельным файлом на устройстве. Max AI проверяет формат и сохраняет доступ к нему. Ответы генерируются локально через llama.cpp; облачный ИИ не используется."
            textSize = 12f
            setTextColor(0xFF8F9DB3.toInt())
            setPadding(0, dp(8), 0, dp(18))
        }, match())
        page.addView(sectionTitle("Плавающая панель"), match())
        page.addView(actionButton("Запустить Max AI поверх приложений") { enableOverlayAndStart() }, marginTop())
        page.addView(actionButton("Остановить плавающую панель") {
            stopService(Intent(this, MaxOverlayService::class.java))
            resultView.text = "Плавающая панель остановлена."
        }, marginTop())
        page.addView(actionButton("Включить анализ текста экрана") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, marginTop())

        page.addView(sectionTitle("Команда в приложении"), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(18) })

        promptInput = EditText(this).apply {
            hint = "Напиши вопрос или команду"
            setTextColor(0xFFF4F7FF.toInt())
            setHintTextColor(0xFF8090A8.toInt())
            setBackgroundColor(0xFF172235.toInt())
            setPadding(dp(12), dp(10), dp(12), dp(10))
            minLines = 2
            maxLines = 5
        }
        page.addView(promptInput, match())
        page.addView(actionButton("Выбрать фото для анализа") { chooseImage() }, marginTop())
        page.addView(actionButton("Голосовой ввод") { startVoiceInput() }, marginTop())
        page.addView(actionButton("Спросить Max AI") { askAi() }, marginTop())
        page.addView(actionButton("Спланировать и выполнить задачу") { createActionPlan() }, marginTop())
        page.addView(actionButton("Проанализировать экран (OCR)") { analyzeScreen() }, marginTop())
        page.addView(actionButton("Выполнить простую команду экрана") { runLocalCommand() }, marginTop())

        resultView = TextView(this).apply {
            text = "Готов к работе."
            textSize = 14f
            setTextColor(0xFFE2E9F5.toInt())
            setPadding(0, dp(18), 0, dp(12))
            autoLinkMask = android.text.util.Linkify.WEB_URLS
            movementMethod = android.text.method.LinkMovementMethod.getInstance()
        }
        page.addView(resultView, match())

        page.addView(TextView(this).apply {
            text = "Для плавающей панели Android попросит разрешение «Поверх других приложений». Для чтения доступного текста интерфейса отдельно включи службу специальных возможностей. Панель не слушает микрофон постоянно: голосовой ввод запускается только после нажатия кнопки."
            textSize = 12f
            setTextColor(0xFF8492A9.toInt())
            setPadding(0, dp(12), 0, dp(8))
        }, match())

        setContentView(ScrollView(this).apply { addView(page) })
    }

    private fun sectionTitle(value: String) = TextView(this).apply {
        text = value
        textSize = 18f
        setTextColor(0xFF7DD3FC.toInt())
        setPadding(0, dp(8), 0, dp(8))
    }

    private fun actionButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
        isAllCaps = false
        setTextColor(0xFFF4F7FF.toInt())
        setBackgroundColor(0xFF243B5A.toInt())
    }

    private fun match() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun marginTop() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(8) }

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
