package com.example.data.speech

import android.content.Context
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
        toggleIfSameFile: Boolean = false,
        onCompletion: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (!file.exists()) {
            onError("ملف الصوت غير موجود.")
            return
        }
        if (toggleIfSameFile && _playingFileName.value == file.name) {
            stop()
            return
        }
        startMediaPlayer(
            playingKey = file.name,
            speed = speed,
            onCompletion = onCompletion,
            onError = onError
        ) { player ->
            player.setDataSource(file.absolutePath)
        }
    }

    fun playAsset(
        context: Context,
        assetPath: String,
        speed: Float = 1.0f,
        onCompletion: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        startMediaPlayer(
            playingKey = assetPath,
            speed = speed,
            onCompletion = onCompletion,
            onError = onError
        ) { player ->
            setAssetDataSource(context, assetPath, player)
        }
    }

    private fun setAssetDataSource(context: Context, assetPath: String, player: MediaPlayer) {
        try {
            context.assets.openFd(assetPath).use { afd ->
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
        } catch (_: Exception) {
            // Compressed APK assets cannot be opened via AssetFileDescriptor; copy to cache once.
            val cacheDir = File(context.cacheDir, "bundled_audio").apply { mkdirs() }
            val cacheFile = File(cacheDir, assetPath.replace('/', '_'))
            if (!cacheFile.exists() || cacheFile.length() == 0L) {
                context.assets.open(assetPath).use { input ->
                    cacheFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            }
            player.setDataSource(cacheFile.absolutePath)
        }
    }

    private fun startMediaPlayer(
        playingKey: String,
        speed: Float,
        onCompletion: () -> Unit,
        onError: (String) -> Unit,
        configureSource: (MediaPlayer) -> Unit
    ) {
        stop()
        var player: MediaPlayer? = null
        try {
            val safeSpeed = speed.coerceIn(0.5f, 2.0f)
            player = MediaPlayer().apply {
                configureSource(this)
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
            _playingFileName.value = playingKey
        } catch (_: Exception) {
            try {
                player?.release()
            } catch (_: Exception) {
            }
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
