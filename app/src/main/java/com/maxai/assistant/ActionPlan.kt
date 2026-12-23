package com.maxai.assistant

import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class PlannedAction(
    val action: String,
    val value: String = "",
    val reason: String = ""
)

data class ActionPlan(
    val summary: String,
    val steps: List<PlannedAction>
) {
    val isExecutable: Boolean get() = steps.isNotEmpty()

    fun preview(): String = buildString {
        append(summary.ifBlank { "План выполнения" })
        append("\n\n")
        if (steps.isEmpty()) {
            append("Безопасный автоматический план не сформирован. Ничего не будет выполнено.")
            return@buildString
        }
        steps.forEachIndexed { index, step ->
            append(index + 1).append(". ").append(stepDescription(step))
            if (step.reason.isNotBlank()) append("\n   ").append(step.reason)
            append("\n")
        }
        append("\nБудут выполнены только перечисленные шаги. Чувствительные действия заблокированы.")
    }

    private fun stepDescription(step: PlannedAction): String = when (step.action) {
        "launch_app" -> "Открыть приложение: ${step.value}"
        "open_url" -> "Открыть сайт: ${step.value}"
        "back" -> "Назад"
        "home" -> "На главный экран"
        "open_notifications" -> "Открыть уведомления"
        "quick_settings" -> "Открыть быстрые настройки"
        "scroll_down" -> "Прокрутить вниз"
        "scroll_up" -> "Прокрутить вверх"
        "swipe_left" -> "Свайп влево"
        "swipe_right" -> "Свайп вправо"
        "swipe_up" -> "Свайп вверх"
        "swipe_down" -> "Свайп вниз"
        "tap_text" -> "Нажать элемент «${step.value}»"
        "type_text" -> "Ввести текст: «${step.value.take(90)}${if (step.value.length > 90) "…" else ""}»"
        "read_screen" -> "Прочитать доступный текст экрана"
        "wait" -> "Подождать ${step.value} мс"
        else -> step.action
    }
}

object ActionPlanParser {
    private val allowedActions = setOf(
        "launch_app", "open_url", "back", "home", "open_notifications", "quick_settings",
        "scroll_down", "scroll_up", "swipe_left", "swipe_right", "swipe_up", "swipe_down",
        "tap_text", "type_text", "read_screen", "wait"
    )
    private val sensitiveLabels = listOf(
        "оплат", "платёж", "платеж", "куп", "покуп", "перевод", "отправ",
        "удал", "подтверд", "подпис", "checkout", "purchase", "buy", "payment",
        "transfer", "delete", "remove", "send", "submit", "confirm", "subscribe"
    )

    fun parse(raw: String): ActionPlan {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        require(start >= 0 && end > start) { "Модель не вернула JSON-план. Повтори запрос." }
        val root = JSONObject(raw.substring(start, end + 1))
        val summary = root.optString("summary", "План выполнения").take(240)
        require(!RestrictedIntentPolicy.isRestricted(summary)) { RestrictedIntentPolicy.denialMessage() }
        val array = root.optJSONArray("steps")
            ?: throw IllegalArgumentException("В плане нет массива steps.")
        require(array.length() in 0..7) { "Допускается от 0 до 7 шагов. Уточни задачу." }

        val steps = ArrayList<PlannedAction>(array.length())
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index)
                ?: throw IllegalArgumentException("Шаг ${index + 1} имеет неверный формат.")
            val action = item.optString("action").trim().lowercase()
            val value = item.optString("value", "").trim()
            val reason = item.optString("reason", "").trim().take(140)
            require(action in allowedActions) { "Недопустимое действие в шаге ${index + 1}: $action" }
            require(!RestrictedIntentPolicy.isRestricted(value)) { RestrictedIntentPolicy.denialMessage() }

            when (action) {
                "launch_app" -> require(value.isNotBlank() && value.length <= 80) {
                    "Укажи название приложения в шаге ${index + 1}."
                }
                "open_url" -> {
                    val uri = Uri.parse(value)
                    require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank()) {
                        "Разрешены только корректные HTTPS-ссылки."
                    }
                }
                "tap_text" -> {
                    require(value.isNotBlank() && value.length <= 80) { "Некорректная цель нажатия." }
                    require(sensitiveLabels.none { value.lowercase().contains(it) }) {
                        "План пытается нажать чувствительную кнопку. Этот шаг заблокирован."
                    }
                }
                "type_text" -> require(value.isNotBlank() && value.length <= 1200) {
                    "Текст для ввода пустой или слишком длинный."
                }
                "wait" -> {
                    val millis = value.toLongOrNull()
                    require(millis != null && millis in 200L..2_000L) {
                        "Ожидание должно быть от 200 до 2000 мс."
                    }
                }
                else -> require(value.isBlank()) { "У шага ${index + 1} не должно быть параметра value." }
            }
            steps += PlannedAction(action, value, reason)
        }
        return ActionPlan(summary, steps)
    }
}

object ActionPlanRunner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun execute(
        service: MaxAccessibilityService,
        plan: ActionPlan,
        onUpdate: (String, Boolean) -> Unit
    ) {
        if (!plan.isExecutable) {
            onUpdate("План пустой. Ничего не выполнялось.", true)
            return
        }
        scope.launch {
            val report = StringBuilder()
            var completed = 0
            for ((index, step) in plan.steps.withIndex()) {
                val result = try {
                    if (step.action == "wait") {
                        delay(step.value.toLong())
                        "Готово: ожидание завершено."
                    } else {
                        withContext(Dispatchers.Main) { service.executePlannedAction(step) }
                    }
                } catch (error: Exception) {
                    "ОШИБКА: ${error.message ?: "Не удалось выполнить шаг."}"
                }
                report.append(index + 1).append(". ").append(result).append("\n")
                onUpdate(report.toString(), false)
                if (result.startsWith("ОШИБКА:")) break
                completed++
                if (step.action != "wait") delay(450)
            }
            val finalText = if (completed == plan.steps.size) {
                "План обработан. Шагов выполнено без ошибки: $completed из ${plan.steps.size}.\n\n$report"
            } else {
                "План остановлен после $completed из ${plan.steps.size} шагов.\n\n$report"
            }
            onUpdate(finalText, true)
        }
    }
}
