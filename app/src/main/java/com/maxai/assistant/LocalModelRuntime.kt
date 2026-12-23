package com.maxai.assistant

import android.content.Context
import com.arm.aichat.AiChat
import com.arm.aichat.InferenceEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * All model loading and generation is performed by llama.cpp on this device.
 * There is intentionally no remote-LLM fallback.
 */
object LocalModelRuntime {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    @Volatile private var engine: InferenceEngine? = null
    @Volatile private var loadedPath: String? = null

    fun generate(
        context: Context,
        prompt: String,
        onUpdate: (text: String, complete: Boolean) -> Unit
    ) {
        scope.launch {
            val result = try {
                mutex.withLock {
                    val model = LocalModelStore.modelFile(context)
                        ?: throw IllegalStateException("Сначала выбери и сохрани GGUF-модель.")
                    val activeEngine = engine ?: AiChat.getInferenceEngine(context.applicationContext)
                        .also { engine = it }

                    withTimeout(90_000L) {
                        activeEngine.state.first {
                            it is InferenceEngine.State.Initialized || it is InferenceEngine.State.Error
                        }
                    }
                    val state = activeEngine.state.value
                    if (state is InferenceEngine.State.Error) {
                        throw state.exception
                    }

                    if (loadedPath != model.absolutePath) {
                        if (state is InferenceEngine.State.ModelReady) {
                            activeEngine.cleanUp()
                        } else if (state is InferenceEngine.State.Error) {
                            activeEngine.cleanUp()
                        }
                        activeEngine.loadModel(model.absolutePath)
                        activeEngine.setSystemPrompt(
                            "Ты Max AI — полезный русскоязычный помощник. Отвечай точно, " +
                                "структурированно и честно. Если не знаешь ответ, скажи об этом. " +
                                "Не утверждай, что выполнил действие, если оно не было выполнено."
                        )
                        loadedPath = model.absolutePath
                    }

                    val answer = StringBuilder()
                    activeEngine.sendUserPrompt(prompt, predictLength = 384).collect { token ->
                        answer.append(token)
                        onUpdate(answer.toString(), false)
                    }
                    answer.toString().ifBlank { "Модель не вернула текстовый ответ." }
                }
            } catch (e: Exception) {
                "Ошибка локального ИИ: ${e.message ?: e.javaClass.simpleName}"
            }
            onUpdate(result, true)
        }
    }
}
