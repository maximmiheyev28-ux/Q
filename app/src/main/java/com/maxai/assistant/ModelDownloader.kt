package com.maxai.assistant

import android.content.Context
import android.os.StatFs
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object ModelDownloader {
    private const val MODEL_NAME = "Qwen3-4B-Q4_K_M.gguf"
    private const val MODEL_URL =
        "https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf"

    fun downloadRecommended(context: Context, onProgress: (Int) -> Unit): File {
        val dir = File(context.filesDir, "models").apply {
            if (!exists() && !mkdirs()) error("Не удалось создать папку моделей.")
        }
        val destination = File(dir, MODEL_NAME)
        val temporary = File(dir, "$MODEL_NAME.download")
        val available = StatFs(context.filesDir.absolutePath).availableBytes
        if (available < 3_000_000_000L) {
            error("Нужно не менее 3 ГБ свободного места для загрузки модели.")
        }

        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MaxAI-Android/1.1")
        }

        try {
            connection.connect()
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                error("Сервер модели вернул HTTP ${connection.responseCode}.")
            }
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                FileOutputStream(temporary).use { output ->
                    val header = ByteArray(4)
                    var headerRead = 0
                    while (headerRead < 4) {
                        val count = input.read(header, headerRead, 4 - headerRead)
                        if (count < 0) break
                        headerRead += count
                    }
                    if (headerRead != 4 || header[0] != 71.toByte() ||
                        header[1] != 71.toByte() || header[2] != 85.toByte() ||
                        header[3] != 70.toByte()) {
                        error("Скачанный файл не прошёл проверку GGUF.")
                    }
                    output.write(header)
                    val buffer = ByteArray(1024 * 1024)
                    var downloaded = 4L
                    var lastPercent = -1
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        if (total > 0) {
                            val percent = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                    output.fd.sync()
                    if (total > 0 && downloaded != total) {
                        error("Загрузка прервалась: получено $downloaded из $total байт.")
                    }
                }
            }
            if (destination.exists() && !destination.delete()) {
                error("Не удалось заменить предыдущий файл модели.")
            }
            if (!temporary.renameTo(destination)) {
                error("Не удалось сохранить загруженную модель.")
            }
            LocalModelStore.registerModelFile(context, destination)
            onProgress(100)
            return destination
        } catch (e: Exception) {
            temporary.delete()
            throw e
        } finally {
            connection.disconnect()
        }
    }
}
