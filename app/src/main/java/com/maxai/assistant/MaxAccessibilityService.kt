package com.maxai.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.hardware.HardwareBuffer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

class MaxAccessibilityService : AccessibilityService() {
    private val mainHandler = Handler(Looper.getMainLooper())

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
        val lower = command.lowercase(java.util.Locale.ROOT)

        if (isSensitiveLabel(lower) || RestrictedIntentPolicy.isRestricted(lower)) {
            return "Это действие недоступно в Max AI."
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
            else -> "Команда не распознана."
        }
    }

    fun executePlannedAction(step: PlannedAction): String = when (step.action) {
        "launch_app" -> result(launchApp(step.value), "не нашёл", "не удалось", "нет доступного")
        "open_url" -> openUrl(step.value)
        "back" -> globalAction(GLOBAL_ACTION_BACK, "Назад.")
        "home" -> globalAction(GLOBAL_ACTION_HOME, "Главный экран.")
        "open_notifications" -> globalAction(GLOBAL_ACTION_NOTIFICATIONS, "Уведомления открыты.")
        "quick_settings" -> globalAction(GLOBAL_ACTION_QUICK_SETTINGS, "Быстрые настройки открыты.")
        "scroll_down" -> result(scroll(true), "не удалось", "недоступна")
        "scroll_up" -> result(scroll(false), "не удалось", "недоступна")
        "swipe_left" -> result(swipe("left"), "не разрешил", "не удалось")
        "swipe_right" -> result(swipe("right"), "не разрешил", "не удалось")
        "swipe_up" -> result(swipe("up"), "не разрешил", "не удалось")
        "swipe_down" -> result(swipe("down"), "не разрешил", "не удалось")
        "tap_text" -> clickByText(step.value, planned = true)
        "type_text" -> typeIntoFocusedField(step.value)
        "read_screen" -> "Текст экрана: ${readVisibleText().take(1200)}"
        else -> "ОШИБКА: действие не поддерживается."
    }

    private fun result(message: String, vararg failures: String): String =
        if (failures.any { message.contains(it, ignoreCase = true) }) "ОШИБКА: $message"
        else "Готово: $message"

    private fun isSensitiveLabel(value: String): Boolean {
        val blocked = listOf(
            "оплат", "платёж", "платеж", "куп", "покуп", "перевод", "отправ",
            "удал", "подтверд", "подпис", "checkout", "purchase", "buy", "payment",
            "transfer", "delete", "remove", "send", "submit", "confirm", "subscribe"
        )
        return blocked.any(value::contains)
    }

    private fun globalAction(action: Int, success: String): String =
        if (performGlobalAction(action)) "Готово: $success"
        else "ОШИБКА: Android отклонил системное действие."

    private fun launchApp(query: String): String {
        if (query.isBlank()) return "Не указано приложение."
        if (RestrictedIntentPolicy.isRestricted(query)) return "Это приложение нельзя открывать из Max AI."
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

    private fun openUrl(raw: String): String {
        if (RestrictedIntentPolicy.isRestricted(raw)) return "ОШИБКА: этот адрес нельзя открывать из Max AI."
        val uri = Uri.parse(raw)
        if (!uri.scheme.equals("https", true) || uri.host.isNullOrBlank()) {
            return "ОШИБКА: разрешены только HTTPS-ссылки."
        }
        return try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "Готово: открываю ${uri.host}."
        } catch (_: Exception) {
            "ОШИБКА: Android не смог открыть ссылку."
        }
    }

    fun readVisibleText(): String {
        val root = rootInActiveWindow ?: return "Нет доступа к содержимому текущего окна."
        val values = linkedSetOf<String>()
        val pending = java.util.ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var visited = 0

        while (pending.isNotEmpty() && visited < 500 && values.size < 180) {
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
            .take(7000)
    }

    fun captureScreenText(onResult: (String) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onResult("Снимок экрана поддерживается на Android 11 и новее.\n${readVisibleText()}")
            return
        }
        if (!ScreenOcr.isReady(this)) {
            onResult("Не установлены OCR-языки. Открой Max AI и установи пакеты русского и английского.\n${readVisibleText()}")
            return
        }

        MaxOverlayService.hideTemporarily()
        mainHandler.postDelayed({
            val callback = object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                    val bitmap = try {
                        val hardwareBuffer: HardwareBuffer = screenshot.hardwareBuffer
                        val wrapped = Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshot.colorSpace)
                        val copy = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                        wrapped?.recycle()
                        hardwareBuffer.close()
                        copy
                    } catch (_: Exception) {
                        null
                    }

                    if (bitmap == null) {
                        MaxOverlayService.restoreAfterCapture()
                        onResult("Android не предоставил изображение экрана.\n${readVisibleText()}")
                        return
                    }

                    ScreenOcr.recognizeAsync(this@MaxAccessibilityService, bitmap) { text ->
                        mainHandler.post {
                            MaxOverlayService.restoreAfterCapture()
                            onResult(text)
                        }
                    }
                }

                override fun onFailure(errorCode: Int) {
                    MaxOverlayService.restoreAfterCapture()
                    onResult("Android запретил снимок этого окна (код $errorCode).\n${readVisibleText()}")
                }
            }

            try {
                val activeAppWindow = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    windows.firstOrNull {
                        it.isActive && it.type == AccessibilityWindowInfo.TYPE_APPLICATION
                    }?.id
                } else null

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && activeAppWindow != null) {
                    takeScreenshotOfWindow(activeAppWindow, mainExecutor, callback)
                } else {
                    takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, callback)
                }
            } catch (error: Exception) {
                MaxOverlayService.restoreAfterCapture()
                onResult("Не удалось получить снимок экрана: ${error.message ?: "ошибка"}\n${readVisibleText()}")
            }
        }, 250)
    }

    private fun scroll(forward: Boolean): String {
        val root = rootInActiveWindow ?: return "Не удалось получить активное окно."
        val pending = java.util.ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var target: AccessibilityNodeInfo? = null
        var visited = 0
        while (pending.isNotEmpty() && visited++ < 500) {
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
        return if (dispatchGesture(gesture, null, null)) "Жест передан Android."
        else "Android не разрешил выполнить жест."
    }

    private fun clickByText(label: String, planned: Boolean = false): String {
        if (label.isBlank()) return "ОШИБКА: укажи название элемента."
        if (planned && isSensitiveLabel(label.lowercase(java.util.Locale.ROOT))) {
            return "ОШИБКА: нажатие на чувствительный элемент заблокировано."
        }
        val root = rootInActiveWindow ?: return "ОШИБКА: нет доступа к экрану."
        val node = root.findAccessibilityNodeInfosByText(label).firstOrNull()
            ?: return "ОШИБКА: элемент «$label» не найден."
        if (node.isPassword) return "ОШИБКА: нажатие на защищённое поле заблокировано."
        var target: AccessibilityNodeInfo? = node
        while (target != null && !target.isClickable) target = target.parent
        return if (target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true)
            "Готово: нажал «$label»." else "ОШИБКА: элемент найден, но Android не разрешил нажатие."
    }

    private fun typeIntoFocusedField(value: String): String {
        if (value.isBlank()) return "ОШИБКА: укажи текст для ввода."
        if (RestrictedIntentPolicy.isRestricted(value)) return "ОШИБКА: этот текст нельзя вводить через Max AI."
        val root = rootInActiveWindow ?: return "ОШИБКА: нет доступа к экрану."
        val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: return "ОШИБКА: сначала вручную выбери текстовое поле."
        if (field.isPassword) return "ОШИБКА: ввод в поля паролей через Max AI отключён."
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return if (field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args))
            "Готово: текст введён." else "ОШИБКА: не удалось ввести текст."
    }

    companion object {
        @Volatile var instance: MaxAccessibilityService? = null
            private set
    }
}
