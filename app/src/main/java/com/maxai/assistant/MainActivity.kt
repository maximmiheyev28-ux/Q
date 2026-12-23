package com.maxai.assistant

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.ViewGroup
import android.widget.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private val worker = Executors.newSingleThreadExecutor()
    private var tts: TextToSpeech? = null
    private lateinit var apiKey: EditText
    private lateinit var prompt: EditText
    private lateinit var output: TextView
    private lateinit var screenText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(0xFFF4F6FA.toInt())
        }
        layout.addView(TextView(this).apply {
            text = "MAX AI"
            textSize = 30f
            setTextColor(0xFF17233A.toInt())
        }, match())

        layout.addView(TextView(this).apply {
            text = "ИИ-помощник для Android: анализ интерфейса, голос и команды."
            textSize = 14f
        }, match())

        val access = Button(this).apply {
            text = "Включить доступ к экрану"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        layout.addView(access, match())

        apiKey = EditText(this).apply {
            hint = "Gemini API key (необязательно для локальных команд)"
            inputType = 129
            singleLine = true
        }
        layout.addView(apiKey, match())

        prompt = EditText(this).apply {
            hint = "Напиши команду или вопрос о текущем экране"
            minLines = 2
        }
        layout.addView(prompt, match())

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Button(this).apply {
            text = "Голос"
            setOnClickListener { listen() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Button(this).apply {
            text = "Спросить ИИ"
            setOnClickListener { askAi() }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Button(this).apply {
            text = "Команда"
            setOnClickListener { runLocalCommand(prompt.text.toString()) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        layout.addView(row, match())

        screenText = TextView(this).apply {
            text = "Содержимое экрана появится здесь после включения службы."
            textSize = 13f
            setPadding(0, 14, 0, 8)
        }
        layout.addView(screenText, match())

        output = TextView(this).apply {
            text = "Готов к работе."
            textSize = 15f
            setTextColor(0xFF17233A.toInt())
            setPadding(0, 14, 0, 12)
        }
        layout.addView(output, match())

        layout.addView(TextView(this).apply {
            text = "Примеры: «назад», «домой», «прокрути вниз», «нажми Поиск», «введи привет», «что на экране». Для облачного анализа добавь свой Gemini API key. Ключ хранится только в памяти приложения до его закрытия."
            textSize = 12f
            setTextColor(0xFF526176.toInt())
        }, match())

        setContentView(ScrollView(this).apply { addView(layout) })
    }

    private fun match() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun listen() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Скажите команду для Max AI")
        }
        try { startActivityForResult(intent, VOICE_REQUEST) }
        catch (_: Exception) { output.text = "Голосовое распознавание недоступно." }
    }

    @Deprecated("Compatibility with Android speech recognizer activity")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VOICE_REQUEST && resultCode == RESULT_OK) {
            val text = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) {
                prompt.setText(text)
                runLocalCommand(text)
            }
        }
    }

    private fun runLocalCommand(text: String) {
        val service = MaxAccessibilityService.instance
        if (service == null) {
            output.text = "Сначала включи службу Max AI в настройках специальных возможностей."
            return
        }
        val result = service.executeCommand(text)
        output.text = result
        tts?.speak(result, TextToSpeech.QUEUE_FLUSH, null, "max-result")
        refreshScreenText()
    }

    private fun refreshScreenText(): String {
        val text = MaxAccessibilityService.instance?.readVisibleText()
            ?: "Служба доступности не включена."
        screenText.text = "Экран: $text"
        return text
    }

    private fun askAi() {
        val key = apiKey.text.toString().trim()
        if (key.isBlank()) {
            output.text = "Для облачного ИИ нужен личный Gemini API key. Без ключа доступны локальные команды."
            return
        }
        val question = prompt.text.toString().trim()
        if (question.isBlank()) {
            output.text = "Сначала напиши вопрос или команду."
            return
        }
        val visible = refreshScreenText()
        output.text = "Анализирую экран и запрос…"
        worker.execute {
            val answer = try { callGemini(key, question, visible) }
            catch (e: Exception) { "Ошибка соединения: ${e.message ?: "неизвестная ошибка"}" }
            runOnUiThread {
                output.text = answer
                tts?.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "max-ai-answer")
            }
        }
    }

    private fun callGemini(key: String, question: String, screen: String): String {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=${key}")
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 30000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        val promptText = """
            Ты Max AI, помощник Android. Отвечай по-русски кратко.
            Текст интерфейса, который Android разрешил прочитать:
            $screen

            Запрос пользователя: $question

            Помогай разобраться с экраном. Не проси пароли, коды подтверждения или платёжные данные.
            Не утверждай, что уже нажал или изменил что-либо: ты только консультируешь.
        """.trimIndent()
        val body = JSONObject().put("contents", JSONArray().put(
            JSONObject().put("parts", JSONArray().put(JSONObject().put("text", promptText)))
        )).toString()
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
        val response = stream.bufferedReader().use { it.readText() }
        if (connection.responseCode !in 200..299) {
            throw IllegalStateException("HTTP ${connection.responseCode}: ${response.take(500)}")
        }
        val json = JSONObject(response)
        return json.getJSONArray("candidates").getJSONObject(0)
            .getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.language = Locale("ru", "RU")
    }

    override fun onDestroy() {
        worker.shutdownNow()
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    companion object { private const val VOICE_REQUEST = 702 }
}
