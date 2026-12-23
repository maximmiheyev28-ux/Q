package com.maxai.assistant

import android.accessibilityservice.AccessibilityService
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
        val lower = command.lowercase()
        val blocked = listOf("оплат", "платёж", "платеж", "купить", "покуп", "перевод",
            "отправ", "удал", "подтверд", "разрешить", "подпис")
        if (blocked.any { lower.contains(it) }) {
            return "Это действие оставлено пользователю. Max AI не выполняет платежи, покупки, отправки, удаления и подтверждения."
        }
        return when {
            lower == "назад" -> {
                performGlobalAction(GLOBAL_ACTION_BACK); "Выполнил: назад."
            }
            lower == "домой" || lower == "на главный экран" -> {
                performGlobalAction(GLOBAL_ACTION_HOME); "Открыл главный экран."
            }
            lower.contains("прокрути вниз") || lower == "вниз" -> scroll(true)
            lower.contains("прокрути вверх") || lower == "вверх" -> scroll(false)
            lower.startsWith("нажми ") -> clickByText(command.substringAfter("нажми ").trim())
            lower.startsWith("введи ") || lower.startsWith("напиши ") -> {
                val value = command.substringAfter(" ").trim()
                typeIntoFocusedField(value)
            }
            lower.contains("что на экране") -> "Текст экрана: ${readVisibleText()}"
            else -> "Не распознал команду. Примеры: назад, домой, прокрути вниз, нажми Поиск, введи привет, что на экране."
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

            // Never forward password fields to the cloud assistant.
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
        val node = findScrollable(root) ?: return "Не нашёл прокручиваемую область."
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                     else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return if (node.performAction(action)) "Прокрутил экран." else "Прокрутка недоступна."
    }

    private fun findScrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val found = node.getChild(i)?.let { findScrollable(it) }
            if (found != null) return found
        }
        return null
    }

    private fun clickByText(label: String): String {
        if (label.isBlank()) return "Укажи название элемента."
        val root = rootInActiveWindow ?: return "Нет доступа к экрану."
        val node = root.findAccessibilityNodeInfosByText(label).firstOrNull()
            ?: return "Элемент «$label» не найден."
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        return if (target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
            "Нажал «$label»." else "Не удалось нажать «$label»."
    }

    private fun typeIntoFocusedField(value: String): String {
        val root = rootInActiveWindow ?: return "Нет доступа к экрану."
        val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return "Сначала вручную выбери текстовое поле."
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
