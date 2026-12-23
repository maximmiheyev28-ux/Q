package com.maxai.assistant

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.IOException

data class LocalModelInfo(val name: String, val sizeBytes: Long)

object LocalModelStore {
    private const val PREFS = "max_ai_local_model"
    private const val KEY_URI = "model_uri"
    private const val KEY_NAME = "model_name"
    private const val KEY_SIZE = "model_size"

    fun saveModel(context: Context, uri: Uri): LocalModelInfo {
        val resolver = context.contentResolver
        val header = resolver.openInputStream(uri)?.use { input ->
            ByteArray(4).also { bytes ->
                var offset = 0
                while (offset < bytes.size) {
                    val count = input.read(bytes, offset, bytes.size - offset)
                    if (count < 0) break
                    offset += count
                }
                if (offset != 4) throw IOException("Файл слишком короткий.")
            }
        } ?: throw IOException("Не удалось прочитать файл.")

        if (header[0] != 71.toByte() || header[1] != 71.toByte() ||
            header[2] != 85.toByte() || header[3] != 70.toByte()) {
            throw IOException("Это не GGUF-файл. Выбери модель с расширением .gguf.")
        }

        var name = "local-model.gguf"
        var size = -1L
        resolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0) name = cursor.getString(nameIndex) ?: name
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
        val info = LocalModelInfo(name, size)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_URI, uri.toString())
            .putString(KEY_NAME, info.name)
            .putLong(KEY_SIZE, info.sizeBytes)
            .apply()
        return info
    }

    fun uri(context: Context): Uri? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_URI, null)?.let(Uri::parse)

    fun status(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val name = prefs.getString(KEY_NAME, null) ?: return "Модель не выбрана."
        val size = prefs.getLong(KEY_SIZE, -1L)
        val sizeText = if (size > 0) " · %.2f ГБ".format(size / 1_073_741_824.0) else ""
        return "Выбрана: $name$sizeText. GGUF проверен; локальный движок ещё не подключён."
    }
}

/** No cloud fallback: requests remain on-device until a native inference backend is installed. */
object LocalModelRuntime {
    fun generate(context: Context, prompt: String): String {
        if (LocalModelStore.uri(context) == null) {
            return "Сначала выбери GGUF-модель в настройках Max AI."
        }
        return "GGUF-модель выбрана, но движок локального инференса пока не подключён. Запрос не отправлялся в интернет."
    }
}