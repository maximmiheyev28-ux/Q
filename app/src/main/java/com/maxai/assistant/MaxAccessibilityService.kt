package com.maxai.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class MaxAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun executeCommand(raw: String): String {
        val command = raw.trim()
        if (command.isBlank()) return "Введи команду."
        val lower = command.lowercase()

        // These operations always remain under direct user control.
        val blocked = listOf("оплат", "платёж", "платеж", "купить", "покуп", "перевод",
            "отправ", "удал", "подтверд", "подпис")
        if (blocked.any { lower.contains(it) }) {
            return "Это действие оставлено пользователю. Max AI не выполняет платежи, покупки, отправки, удаления и подтверждения."
        }

        return when {
            lower == "назад" -> globalAction(GLOBAL_ACTION_BACK, "Выполнил: назад.")
            lower == "домой" || lower == "на главный экран" ->
                globalAction(GLOBAL_ACTION_HOME, "Открыл главный экран.")
            lower == "открыть уведомления" ->
                globalAction(GLOBAL_ACTION_NOTIFICATIONS, "Открыл панель уведомлений.")
            lower == "быстрые настройки" ->
                globalAction(GLOBAL_ACTION_QUICK_SETTINGS, "Открыл быстрые настройки.")
            lower.startsWith("открой приложение ") || lower.startsWith("запусти приложение ") ->
                launchApp(command.substringAfter("приложение ", "").trim())
            lower.contains("свайп вверх") || lower == "смахни вверх" -> swipe("up")
            lower.contains("свайп вниз") || lower == "смахни вниз" -> swipe("down")
            lower.contains("свайп влево") || lower == "смахни влево" -> swipe("left")
            lower.contains("свайп вправо") || lower == "смахни вправо" -> swipe("right")
            lower.contains("прокрути вниз") || lower == "вниз" -> scroll(true)
            lower.contains("прокрути вверх") || lower == "вверх" -> scroll(false)
            lower.startsWith("нажми ") -> clickByText(command.substringAfter("нажми ").trim())
            lower.startsWith("введи ") || lower.startsWith("напиши ") ->
                typeIntoFocusedField(command.substringAfter(" ").trim())
            lower == "что на экране" || lower == "прочитай экран" ->
                "Текст экрана: ${readVisibleText()}"
            else -> "Команда не распознана. Примеры: открой приложение YouTube, назад, домой, открыть уведомления, быстрые настройки, свайп вверх, прокрути вниз, нажми Поиск, введи привет, что на экране."
        }
    }

    private fun globalAction(action: Int, success: String): String =
        if (performGlobalAction(action)) success else "Android отклонил системное действие."

    private fun launchApp(query: String): String {
        if (query.isBlank()) return "Укажи название приложения."
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = packageManager.queryIntentActivities(launcher, 0)
        val target = matches.firstOrNull {
            it.loadLabel(packageManager).toString().equals(query, ignoreCase = true)
        } ?: matches.firstOrNull {
            it.loadLabel(packageManager).toString().contains(query, ignoreCase = true)
        } ?: return "Не нашёл установленное приложение «$query»."
        val intent = packageManager.getLaunchIntentForPackage(target.activityInfo.packageName)
            ?: return "У приложения «$query» нет доступного способа запуска."
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            "Открываю приложение «${target.loadLabel(packageManager)}»."
        } catch (_: Exception) {
            "Не удалось открыть приложение «$query»."
        }
    }

    fun readVisibleText(): String {
        val root = rootInActiveWindow ?: return "Нет доступа к содержимому текущего окна."
        val values = linkedSetOf<String>()
        val pending = java.util.ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var visited = 0

        while (pending.isNotEmpty() && visited < 400 && values.size < 120) {
            val node = pending.removeLast()
            visited++
            if (!node.isPassword && !node.isEditable) {
                node.text?.toString()?.takeIf { it.isNotBlank() }?.let(values::add)
                node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(values::add)
            }
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let(pending::addLast)
            }
        }
        return values.joinToString(" | ")
            .ifBlank { "Доступный текст не найден." }
            .take(5000)
    }

    private fun scroll(forward: Boolean): String {
        val root = rootInActiveWindow ?: return "Не удалось получить активное окно."
        val pending = java.util.ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var target: AccessibilityNodeInfo? = null
        var visited = 0
        while (pending.isNotEmpty() && visited++ < 400) {
            val node = pending.removeFirst()
            if (node.isScrollable) {
                target = node
                break
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let(pending::addLast)
        }
        val node = target ?: return "Не нашёл прокручиваемую область."
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                     else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return if (node.performAction(action)) "Прокрутил экран." else "Прокрутка недоступна."
    }

    private fun swipe(direction: String): String {
        val width = resources.displayMetrics.widthPixels.toFloat()
        val height = resources.displayMetrics.heightPixels.toFloat()
        val path = Path()
        val points = when (direction) {
            "up" -> floatArrayOf(width * .5f, height * .78f, width * .5f, height * .28f)
            "down" -> floatArrayOf(width * .5f, height * .28f, width * .5f, height * .78f)
            "left" -> floatArrayOf(width * .82f, height * .5f, width * .18f, height * .5f)
            else -> floatArrayOf(width * .18f, height * .5f, width * .82f, height * .5f)
        }
        path.moveTo(points[0], points[1])
        path.lineTo(points[2], points[3])
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 350))
            .build()
        return if (dispatchGesture(gesture, null, null)) "Жест отправлен Android."
        else "Android не разрешил выполнить жест."
    }

    private fun clickByText(label: String): String {
        if (label.isBlank()) return "Укажи название элемента."
        val root = rootInActiveWindow ?: return "Нет доступа к экрану."
        val node = root.findAccessibilityNodeInfosByText(label).firstOrNull()
            ?: return "Элемент «$label» не найден."
        if (node.isPassword) return "Нажатие на защищённое поле заблокировано."
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        return if (target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
            "Нажал «$label»." else "Элемент найден, но Android не разрешил нажатие."
    }

    private fun typeIntoFocusedField(value: String): String {
        if (value.isBlank()) return "Укажи текст для ввода."
        val root = rootInActiveWindow ?: return "Нет доступа к экрану."
        val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return "Сначала вручную выбери текстовое поле."
        if (field.isPassword) return "Ввод в поля паролей через Max AI отключён."
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return if (field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
            "Текст введён." else "Не удалось ввести текст."
    }

    companion object {
        @Volatile var instance: MaxAccessibilityService? = null
            private set
    }
}
