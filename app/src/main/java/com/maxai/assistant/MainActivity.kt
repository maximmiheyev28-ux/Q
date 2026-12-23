package com.maxai.assistant

import android.app.Activity
import android.content.Intent
import android.net.Uri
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
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var keyInput: EditText
    private lateinit var promptInput: EditText
    private lateinit var resultView: TextView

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
            text = "Твой помощник поверх приложений. Нажми на плавающую панель, чтобы спросить текстом или голосом."
            textSize = 14f
            setTextColor(0xFFB4C0D4.toInt())
            setPadding(0, dp(8), 0, dp(18))
        }, match())

        page.addView(sectionTitle("Подключение ИИ"), match())
        keyInput = EditText(this).apply {
            hint = "Gemini API key"
            setSingleLine(true)
            setTextColor(0xFFF4F7FF.toInt())
            setHintTextColor(0xFF8090A8.toInt())
            setBackgroundColor(0xFF172235.toInt())
            setPadding(dp(12), dp(10), dp(12), dp(10))
            inputType = 129
            SecureApiKeyStore.load(this@MainActivity)?.let { setText(it) }
        }
        page.addView(keyInput, match())

        page.addView(actionButton("Сохранить защищённый ключ") { saveKey() }, marginTop())
        page.addView(TextView(this).apply {
            text = "Ключ шифруется Android Keystore на устройстве и не попадает в GitHub. Google Search включён по умолчанию в плавающей панели; доступность и стоимость поиска зависят от лимитов аккаунта Google."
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
        page.addView(actionButton("Голосовой ввод") { startVoiceInput() }, marginTop())
        page.addView(actionButton("Спросить Max AI") { askAi() }, marginTop())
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

    private fun saveKey() {
        val key = keyInput.text.toString().trim()
        if (key.isBlank()) {
            resultView.text = "Вставь API key перед сохранением."
            return
        }
        try {
            SecureApiKeyStore.save(this, key)
            resultView.text = "Ключ сохранён в зашифрованном виде на этом устройстве."
        } catch (e: Exception) {
            resultView.text = "Не удалось сохранить ключ: " + (e.message ?: "ошибка Android Keystore")
        }
    }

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
        } else if (requestCode == REQUEST_VOICE && resultCode == RESULT_OK) {
            val words = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!words.isNullOrBlank()) {
                promptInput.setText(words)
                askAi()
            }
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

    private fun askAi() {
        val key = SecureApiKeyStore.load(this)
        if (key.isNullOrBlank()) {
            resultView.text = "Сначала сохрани Gemini API key."
            return
        }
        val question = promptInput.text.toString().trim()
        if (question.isBlank()) {
            resultView.text = "Сначала напиши запрос."
            return
        }

        resultView.text = "Max AI ищет информацию и готовит ответ…"
        val screen = MaxAccessibilityService.instance?.readVisibleText().orEmpty()
        worker.execute {
            val answer = try {
                GeminiClient.ask(key, question, screen, true).displayText
            } catch (e: Exception) {
                "Ошибка запроса: " + (e.message ?: "неизвестная ошибка")
            }
            runOnUiThread { resultView.text = answer }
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
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_OVERLAY = 710
        private const val REQUEST_VOICE = 711
    }
}
