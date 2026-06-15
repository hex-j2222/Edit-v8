package com.nebula.editor.util

import android.content.Context

/**
 * Legacy flavor (API 21-23): YoutubeDL not supported.
 * Python runtime requires API 24+.
 */
object YoutubeDLHelper {
    fun isSupported(): Boolean = false

    fun download(
        context: Context,
        url: String,
        outputPath: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        onError("Download from URL requires Android 7.0 (API 24) or higher.")
    }

    fun init(context: Context) {
        // Not supported on this Android version
    }
}
