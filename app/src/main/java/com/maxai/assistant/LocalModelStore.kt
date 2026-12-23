package com.maxai.assistant

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

data class LocalModelInfo(val name: String, val sizeBytes: Long, val file: File)

object LocalModelStore {
    private const val PREFS = "max_ai_local_model"
    private const val KEY_PATH = "model_path"
    private const val KEY_NAME = "model_name"
    private const val KEY_SIZE = "model_size"
    private const val KEY_MMPROJ_PATH = "mmproj_path"

    /** Copies a user-selected GGUF into private app storage so native code can mmap it. */
    fun saveModel(context: Context, uri: Uri): LocalModelInfo {
        val resolver = context.contentResolver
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
        if (!name.endsWith(".gguf", ignoreCase = true)) {
            throw IOException("Выбранный файл должен иметь расширение .gguf.")
        }
        if (size > 0) {
            val available = StatFs(context.filesDir.absolutePath).availableBytes
            if (available < size + 256L * 1024L * 1024L) {
                throw IOException("Недостаточно свободного места для копирования модели.")
            }
        }

        val modelsDir = File(context.filesDir, "models").apply {
            if (!exists() && !mkdirs()) throw IOException("Не удалось создать папку моделей.")
        }
        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
        val target = File(modelsDir, safeName)
        val temp = File(modelsDir, "$safeName.part")

        resolver.openInputStream(uri)?.use { input ->
            val header = ByteArray(4)
            var read = 0
            while (read < header.size) {
                val n = input.read(header, read, header.size - read)
                if (n < 0) break
                read += n
            }
            if (read != 4 || header[0] != 71.toByte() || header[1] != 71.toByte() ||
                header[2] != 85.toByte() || header[3] != 70.toByte()) {
                throw IOException("Файл не прошёл проверку GGUF.")
            }
            FileOutputStream(temp).use { output ->
                output.write(header)
                input.copyTo(output, 1024 * 1024)
                output.fd.sync()
            }
        } ?: throw IOException("Не удалось открыть выбранный файл.")

        if (size > 0 && temp.length() != size) {
            temp.delete()
            throw IOException("Размер скопированного файла не совпадает с исходным.")
        }
        if (target.exists() && !target.delete()) {
            temp.delete()
            throw IOException("Не удалось заменить предыдущую модель.")
        }
        if (!temp.renameTo(target)) {
            temp.delete()
            throw IOException("Не удалось сохранить модель во внутреннюю память.")
        }

        val info = LocalModelInfo(name, target.length(), target)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PATH, target.absolutePath)
            .putString(KEY_NAME, info.name)
            .putLong(KEY_SIZE, info.sizeBytes)
            .remove(KEY_MMPROJ_PATH)
            .apply()
        return info
    }

    fun registerModelFile(context: Context, file: File, displayName: String = file.name) {
        require(file.isFile && file.canRead()) { "Файл модели недоступен." }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PATH, file.absolutePath)
            .putString(KEY_NAME, displayName)
            .putLong(KEY_SIZE, file.length())
            .remove(KEY_MMPROJ_PATH)
            .apply()
    }

    fun registerModelFiles(context: Context, model: File, projector: File, displayName: String = model.name) {
        require(model.isFile && model.canRead()) { "Файл языковой модели недоступен." }
        require(projector.isFile && projector.canRead()) { "Файл визуального модуля недоступен." }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PATH, model.absolutePath)
            .putString(KEY_NAME, displayName)
            .putLong(KEY_SIZE, model.length())
            .putString(KEY_MMPROJ_PATH, projector.absolutePath)
            .apply()
    }

    fun visionProjectorFile(context: Context): File? {
        val path = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MMPROJ_PATH, null) ?: return null
        return File(path).takeIf { it.isFile && it.canRead() }
    }

    fun modelFile(context: Context): File? {
        val path = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PATH, null) ?: return null
        return File(path).takeIf { it.isFile && it.canRead() }
    }

    fun status(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val name = prefs.getString(KEY_NAME, null) ?: return "Модель не выбрана."
        val size = prefs.getLong(KEY_SIZE, -1L)
        val sizeText = if (size > 0) " · %.2f ГБ".format(size / 1_073_741_824.0) else ""
        val ready = modelFile(context) != null
        return if (ready) {
            val vision = visionProjectorFile(context)
            if (vision != null) "Мультимодальная модель сохранена: $name$sizeText · фото и экран понимаются локально."
            else "Модель сохранена: $name$sizeText. Готова к локальной загрузке."
        }
        else "Файл модели недоступен. Выбери GGUF ещё раз."
    }
}
