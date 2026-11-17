package com.example.data.speech

import android.media.MediaPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

class AudioPlayer {
    private var mediaPlayer: MediaPlayer? = null
    private val _playingFileName = MutableStateFlow<String?>(null)
    val playingFileName: StateFlow<String?> = _playingFileName.asStateFlow()

    fun play(file: File, onError: (String) -> Unit = {}) {
        if (!file.exists()) {
            onError("ملف الصوت غير موجود.")
            return
        }
        if (_playingFileName.value == file.name) {
            stop()
            return
        }
        stop()
        try {
            val player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stop()
                }
                setOnErrorListener { _, _, _ ->
                    stop()
                    onError("تعذّر تشغيل الملف الصوتي.")
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = player
            _playingFileName.value = file.name
        } catch (_: Exception) {
            stop()
            onError("تعذّر تشغيل الملف الصوتي.")
        }
    }

    fun stop() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        _playingFileName.value = null
    }
}
