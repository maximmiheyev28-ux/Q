package com.maxai.assistant

import android.content.Context
import android.os.Debug
import java.io.File

/**
 * Per-process memory guard. Android reports PSS, including resident native
 * llama.cpp allocations and managed Java/Kotlin memory.
 */
object ProcessMemoryGuard {
    const val HARD_LIMIT_BYTES = 4_831_838_208L // 4.5 GiB
    const val SOFT_LIMIT_BYTES = 4_294_967_296L // 4.0 GiB
    private const val LOAD_RESERVE_BYTES = 536_870_912L // 512 MiB

    fun currentPssBytes(context: Context): Long {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        return info.totalPss.toLong().coerceAtLeast(0L) * 1024L
    }

    fun preflightError(context: Context, model: File, projector: File?): String? {
        val current = currentPssBytes(context)
        val weights = model.length() + (projector?.length() ?: 0L)
        val estimate = current + weights + LOAD_RESERVE_BYTES
        return if (estimate > SOFT_LIMIT_BYTES) {
            "Загрузка отменена ради ограничения памяти 4,5 ГиБ. Сейчас процесс использует " +
                format(current) + ", а консервативная оценка с моделью — " + format(estimate) + "."
        } else null
    }

    fun isOverSoftLimit(context: Context): Boolean =
        currentPssBytes(context) >= SOFT_LIMIT_BYTES

    fun usageLabel(context: Context): String {
        val used = currentPssBytes(context)
        return "Память Max AI: ${format(used)} / 4,5 ГиБ"
    }

    fun format(bytes: Long): String =
        String.format(java.util.Locale.US, "%.2f ГиБ", bytes.toDouble() / 1_073_741_824.0)
}
