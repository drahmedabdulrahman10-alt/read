package com.example.data.speech

import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

class AudioPlayer {
    private var mediaPlayer: MediaPlayer? = null
    private val _playingFileName = MutableStateFlow<String?>(null)
    val playingFileName: StateFlow<String?> = _playingFileName.asStateFlow()

    fun play(
        file: File,
        speed: Float = 1.0f,
        onCompletion: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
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
            val safeSpeed = speed.coerceIn(0.5f, 2.0f)
            val player = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stop()
                    onCompletion()
                }
                setOnErrorListener { _, _, _ ->
                    stop()
                    onError("تعذّر تشغيل الملف الصوتي.")
                    true
                }
                prepare()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && safeSpeed != 1.0f) {
                    applyPlaybackSpeed(this, safeSpeed)
                }
                if (!isPlaying) {
                    start()
                }
            }
            mediaPlayer = player
            _playingFileName.value = file.name
        } catch (_: Exception) {
            stop()
            onError("تعذّر تشغيل الملف الصوتي.")
        }
    }

    fun setSpeed(speed: Float) {
        val player = mediaPlayer ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && player.isPlaying) {
            applyPlaybackSpeed(player, speed.coerceIn(0.5f, 2.0f))
        }
    }

    private fun applyPlaybackSpeed(player: MediaPlayer, speed: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                player.playbackParams = player.playbackParams.setSpeed(speed)
            } catch (_: Exception) {
                try {
                    player.playbackParams = PlaybackParams().setSpeed(speed)
                } catch (_: Exception) {
                }
            }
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
