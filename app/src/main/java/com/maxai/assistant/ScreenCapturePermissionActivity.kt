package com.maxai.assistant

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast

/**
 * Shows Android's system consent UI. MediaProjection consent is intentionally
 * requested for every new capture session; the result is never cached.
 */
class ScreenCapturePermissionActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (LiveScreenCaptureService.isRunning) {
            MaxOverlayService.updateLiveStatus("ЭКРАН LIVE · наблюдение уже включено")
            finish()
            return
        }

        try {
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            @Suppress("DEPRECATION")
            startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
        } catch (error: Exception) {
            MaxOverlayService.updateLiveStatus("Не удалось запросить доступ к экрану: ${error.message ?: "ошибка"}")
            finish()
        }
    }

    @Deprecated("MediaProjection consent result is delivered through the activity result API.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CAPTURE) return

        if (resultCode == RESULT_OK && data != null) {
            try {
                val serviceIntent = Intent(this, LiveScreenCaptureService::class.java).apply {
                    putExtra(LiveScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
                    putExtra(LiveScreenCaptureService.EXTRA_RESULT_DATA, data)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(serviceIntent)
                } else {
                    startService(serviceIntent)
                }
                MaxOverlayService.updateLiveStatus("ЭКРАН LIVE · запускаю локальный анализ")
            } catch (error: Exception) {
                MaxOverlayService.updateLiveStatus("Не удалось запустить наблюдение: ${error.message ?: "ошибка"}")
            }
        } else {
            MaxOverlayService.updateLiveStatus("Наблюдение не включено: разрешение не выдано")
        }
        finish()
    }

    companion object {
        private const val REQUEST_CAPTURE = 9401
    }
}
