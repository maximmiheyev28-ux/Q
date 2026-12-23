package com.maxai.assistant

import android.content.Context
import android.os.StatFs
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads a matched local language-model + vision-projector pair.
 * Internet is used only to fetch weights; inference remains on-device.
 */
object ModelDownloader {
    private const val MODEL_NAME = "Qwen3VL-4B-Instruct-Q4_K_M.gguf"
    private const val PROJECTOR_NAME = "mmproj-Qwen3VL-4B-Instruct-Q8_0.gguf"
    private const val MODEL_URL =
        "https://huggingface.co/Qwen/Qwen3-VL-4B-Instruct-GGUF/resolve/main/Qwen3VL-4B-Instruct-Q4_K_M.gguf"
    private const val PROJECTOR_URL =
        "https://huggingface.co/Qwen/Qwen3-VL-4B-Instruct-GGUF/resolve/main/mmproj-Qwen3VL-4B-Instruct-Q8_0.gguf"

    fun downloadRecommended(context: Context, onProgress: (Int) -> Unit): File {
        val dir = File(context.filesDir, "models").apply {
            if (!exists() && !mkdirs()) throw IOException("Не удалось создать папку моделей.")
        }
        val model = File(dir, MODEL_NAME)
        val projector = File(dir, PROJECTOR_NAME)
        val modelTemp = File(dir, "$MODEL_NAME.download")
        val projectorTemp = File(dir, "$PROJECTOR_NAME.download")

        val available = StatFs(context.filesDir.absolutePath).availableBytes
        if (available < 3_600_000_000L) {
            throw IOException("Для пары мультимодальных файлов нужно не менее 3,6 ГБ свободного места.")
        }

        try {
            downloadFile(MODEL_URL, modelTemp, 1_500_000_000L) { percent ->
                onProgress((percent * 85) / 100)
            }
            downloadFile(PROJECTOR_URL, projectorTemp, 200_000_000L) { percent ->
                onProgress(85 + (percent * 15) / 100)
            }

            replaceFile(modelTemp, model)
            try {
                replaceFile(projectorTemp, projector)
            } catch (error: Exception) {
                model.delete()
                throw error
            }

            LocalModelStore.registerModelFiles(context, model, projector, MODEL_NAME)
            onProgress(100)
            return model
        } catch (error: Exception) {
            modelTemp.delete()
            projectorTemp.delete()
            throw error
        }
    }

    private fun downloadFile(
        url: String,
        destination: File,
        minSizeBytes: Long,
        onProgress: (Int) -> Unit
    ) {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 90_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MaxAI-Android/1.5")
        }
        try {
            connection.connect()
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Сервер модели вернул HTTP ${connection.responseCode}.")
            }
            val total = connection.contentLengthLong
            if (total < minSizeBytes) {
                throw IOException("Сервер вернул подозрительно маленький файл модели.")
            }
            connection.inputStream.use { input ->
                FileOutputStream(destination).use { output ->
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
                        throw IOException("Файл не прошёл проверку формата GGUF.")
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
                        val percent = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                    output.fd.sync()
                    if (downloaded != total || downloaded < minSizeBytes) {
                        throw IOException("Файл загрузился не полностью: ${downloaded} из ${total} байт.")
                    }
                }
            }
        } catch (error: Exception) {
            destination.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun replaceFile(source: File, target: File) {
        if (target.exists() && !target.delete()) {
            throw IOException("Не удалось заменить файл ${target.name}.")
        }
        if (!source.renameTo(target)) {
            throw IOException("Не удалось сохранить файл ${target.name}.")
        }
    }
}
