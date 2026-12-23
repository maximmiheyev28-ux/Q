package com.maxai.assistant

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Russian/English OCR runs entirely on-device. Screenshots are never written to disk
 * and are discarded as soon as OCR is complete.
 */
object ScreenOcr {
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var tess: TessBaseAPI? = null
    @Volatile private var initializedPath: String? = null

    fun isReady(context: Context): Boolean {
        val directory = File(context.filesDir, "tesseract/tessdata")
        return File(directory, "rus.traineddata").length() > 500_000L &&
            File(directory, "eng.traineddata").length() > 500_000L
    }

    fun status(context: Context): String =
        if (isReady(context)) "OCR готов: русский + английский."
        else "OCR не установлен. Нужны языковые данные русского и английского."

    fun downloadLanguageData(context: Context, onProgress: (String) -> Unit) {
        val dataDir = File(context.filesDir, "tesseract/tessdata")
        if (!dataDir.exists() && !dataDir.mkdirs()) {
            throw IOException("Не удалось создать папку языковых данных OCR.")
        }

        listOf("rus", "eng").forEach { language ->
            val destination = File(dataDir, "$language.traineddata")
            if (destination.length() > 500_000L) {
                onProgress("$language: уже установлен")
                return@forEach
            }
            val temporary = File(dataDir, "$language.traineddata.part")
            val connection = (URL(
                "https://raw.githubusercontent.com/tesseract-ocr/tessdata_fast/4.1.0/$language.traineddata"
            ).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 60_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MaxAI-Android/1.3")
            }
            try {
                connection.connect()
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("Не удалось скачать язык $language (HTTP ${connection.responseCode}).")
                }
                val expected = connection.contentLengthLong
                if (expected < 500_000L) throw IOException("Некорректный файл языковых данных $language.")
                connection.inputStream.use { input ->
                    FileOutputStream(temporary).use { output ->
                        input.copyTo(output, 256 * 1024)
                        output.fd.sync()
                    }
                }
                if (temporary.length() != expected || temporary.length() < 500_000L) {
                    throw IOException("Файл $language скачан не полностью.")
                }
                if (destination.exists() && !destination.delete()) {
                    throw IOException("Не удалось обновить файл $language.")
                }
                if (!temporary.renameTo(destination)) {
                    throw IOException("Не удалось сохранить языковые данные $language.")
                }
                onProgress("$language: установлено")
            } catch (error: Exception) {
                temporary.delete()
                throw error
            } finally {
                connection.disconnect()
            }
        }
        recycle()
    }

    @Synchronized
    fun recognize(context: Context, bitmap: Bitmap): String {
        if (!isReady(context)) {
            throw IOException("Сначала установи OCR-пакеты русского и английского в главном меню.")
        }

        val path = File(context.filesDir, "tesseract").absolutePath
        var api = tess
        if (api == null || initializedPath != path) {
            try { api?.recycle() } catch (_: Exception) {}
            val candidate = TessBaseAPI()
            if (!candidate.init(path, "rus+eng", TessBaseAPI.OEM_LSTM_ONLY)) {
                candidate.recycle()
                throw IOException("Tesseract не смог загрузить русскую и английскую модели.")
            }
            tess = candidate
            initializedPath = path
            api = candidate
        }

        val maxDimension = 2200
        val source = if (bitmap.width > maxDimension || bitmap.height > maxDimension) {
            val scale = minOf(
                maxDimension.toFloat() / bitmap.width,
                maxDimension.toFloat() / bitmap.height
            )
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap

        return try {
            api!!.setImage(source)
            api!!.getUTF8Text().orEmpty().trim().take(10_000)
        } finally {
            if (source !== bitmap) source.recycle()
        }.ifBlank { "OCR не обнаружил читаемого текста на снимке экрана." }
    }

    fun recognizeAsync(context: Context, bitmap: Bitmap, callback: (String) -> Unit) {
        worker.execute {
            val result = try {
                recognize(context.applicationContext, bitmap)
            } catch (error: Exception) {
                "Не удалось распознать экран: ${error.message ?: "ошибка OCR"}"
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            callback(result)
        }
    }

    @Synchronized
    fun recycle() {
        try { tess?.recycle() } catch (_: Exception) {}
        tess = null
        initializedPath = null
    }
}
