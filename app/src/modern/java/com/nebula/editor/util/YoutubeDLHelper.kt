package com.nebula.editor.util

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import timber.log.Timber

/**
 * Modern flavor (API 24+): Full YoutubeDL support.
 */
object YoutubeDLHelper {
    private var initialized = false

    fun isSupported(): Boolean = true

    fun init(context: Context) {
        if (initialized) return
        try {
            YoutubeDL.getInstance().init(context)
            initialized = true
            Timber.d("YoutubeDL initialized")
        } catch (e: YoutubeDLException) {
            Timber.e(e, "YoutubeDL init failed")
        }
    }

    fun download(
        context: Context,
        url: String,
        outputPath: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!initialized) init(context)

        Thread {
            try {
                val request = YoutubeDLRequest(url).apply {
                    addOption("-x")
                    addOption("--audio-format", "m4a")
                    addOption("--audio-quality", "0")
                    addOption("-o", outputPath)
                }
                YoutubeDL.getInstance().execute(request)
                onSuccess(outputPath)
            } catch (e: Exception) {
                Timber.e(e, "Download failed")
                onError(e.message ?: "Download failed")
            }
        }.start()
    }
}
