package com.example.data.speech

import android.content.Context
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

interface WordAudioPlayer {
    fun play(
        file: File,
        speed: Float = 1.0f,
        toggleIfSameFile: Boolean = false,
        onCompletion: () -> Unit = {},
        onError: (String) -> Unit = {}
    )

    fun playAssetSegment(
        assetPath: String,
        startMs: Long,
        endMs: Long,
        context: Context? = null,
        speed: Float = 1.0f,
        paddingMs: Long = AudioPlayer.DEFAULT_SEGMENT_PADDING_MS,
        onCompletion: () -> Unit = {},
        onError: (String) -> Unit = {}
    )

    fun stop()
}

class AudioPlayer(
    private val appContext: Context? = null
) : WordAudioPlayer {
    private var mediaPlayer: MediaPlayer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var segmentToken: Any? = null

    private val _playingFileName = MutableStateFlow<String?>(null)
    val playingFileName: StateFlow<String?> = _playingFileName.asStateFlow()

    override fun play(
        file: File,
        speed: Float,
        toggleIfSameFile: Boolean,
        onCompletion: () -> Unit,
        onError: (String) -> Unit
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

    override fun playAssetSegment(
        assetPath: String,
        startMs: Long,
        endMs: Long,
        context: Context?,
        speed: Float,
        paddingMs: Long,
        onCompletion: () -> Unit,
        onError: (String) -> Unit
    ) {
        val ctx = context ?: appContext
        if (ctx == null) {
            onError("لا يتوفّر سياق تشغيل الصوت.")
            return
        }
        if (assetPath.isBlank() || startMs < 0L || endMs <= startMs) {
            onError("نطاق المقطع الصوتي غير صالح.")
            return
        }

        stop()
        val token = Any()
        segmentToken = token
        val finished = AtomicBoolean(false)
        val started = AtomicBoolean(false)
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        val targetEndMs = endMs + paddingMs.coerceAtLeast(0L)

        fun finishSuccess() {
            if (segmentToken === token && finished.compareAndSet(false, true)) {
                stop()
                onCompletion()
            }
        }

        fun finishError(msg: String) {
            if (segmentToken === token && finished.compareAndSet(false, true)) {
                stop()
                onError(msg)
            }
        }

        var player: MediaPlayer? = null
        try {
            val mp = MediaPlayer()
            player = mp
            setAssetDataSource(ctx, assetPath, mp)
            mp.setOnCompletionListener { finishSuccess() }
            mp.setOnErrorListener { _, _, _ ->
                finishError("تعذّر تشغيل الملف الصوتي.")
                true
            }
            mp.prepare()

            mediaPlayer = mp
            _playingFileName.value = "$assetPath@$startMs-$endMs"

            fun beginPlaybackAndScheduleStop() {
                if (segmentToken !== token || mediaPlayer !== mp) return
                if (!started.compareAndSet(false, true)) return
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && safeSpeed != 1.0f) {
                        applyPlaybackSpeed(mp, safeSpeed)
                    }
                    if (!mp.isPlaying) {
                        mp.start()
                    }
                    val wallMaxMs = (((targetEndMs - startMs).coerceAtLeast(40L)) / safeSpeed).toLong() + 80L
                    val deadlineUptime = SystemClock.uptimeMillis() + wallMaxMs
                    val checkStopRunnable = object : Runnable {
                        override fun run() {
                            if (segmentToken !== token || mediaPlayer !== mp) return
                            val curPos = try {
                                mp.currentPosition.toLong()
                            } catch (_: Exception) {
                                targetEndMs
                            }
                            val now = SystemClock.uptimeMillis()
                            if (curPos >= targetEndMs || now >= deadlineUptime) {
                                finishSuccess()
                            } else {
                                val remMs = (((targetEndMs - curPos) / safeSpeed).toLong()).coerceIn(15L, 40L)
                                mainHandler.postAtTime(this, token, now + remMs)
                            }
                        }
                    }
                    val initialDelay = (((targetEndMs - startMs) / safeSpeed).toLong()).coerceIn(20L, 40L)
                    mainHandler.postAtTime(
                        checkStopRunnable,
                        token,
                        SystemClock.uptimeMillis() + initialDelay
                    )
                } catch (_: Exception) {
                    finishError("تعذّر تشغيل المقطع الصوتي.")
                }
            }

            if (startMs > 0L) {
                mp.setOnSeekCompleteListener { beginPlaybackAndScheduleStop() }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    mp.seekTo(startMs, MediaPlayer.SEEK_CLOSEST)
                } else {
                    mp.seekTo(startMs.toInt())
                }
                mainHandler.postAtTime(
                    { beginPlaybackAndScheduleStop() },
                    token,
                    SystemClock.uptimeMillis() + 120L
                )
            } else {
                beginPlaybackAndScheduleStop()
            }
        } catch (_: Exception) {
            try {
                player?.release()
            } catch (_: Exception) {
            }
            if (segmentToken === token && finished.compareAndSet(false, true)) {
                stop()
                onError("تعذّر تشغيل الملف الصوتي.")
            } else {
                stop()
            }
        }
    }

    fun currentPositionMs(): Long? {
        val player = mediaPlayer ?: return null
        return try {
            if (player.isPlaying) player.currentPosition.toLong().coerceAtLeast(0L) else null
        } catch (_: Exception) {
            null
        }
    }

    private fun setAssetDataSource(context: Context, assetPath: String, player: MediaPlayer) {
        try {
            context.assets.openFd(assetPath).use { afd ->
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
        } catch (_: Exception) {
            // Compressed APK assets cannot be opened via AssetFileDescriptor; copy with content hash.
            val cacheDir = File(context.cacheDir, "bundled_audio").apply { mkdirs() }
            val bytes = context.assets.open(assetPath).use { it.readBytes() }
            val cacheFile = resolveBundledAudioCacheFile(cacheDir, assetPath, bytes)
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

    override fun stop() {
        segmentToken?.let { token ->
            mainHandler.removeCallbacksAndMessages(token)
        }
        segmentToken = null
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

    companion object {
        const val DEFAULT_SEGMENT_PADDING_MS = 60L
        internal fun resolveBundledAudioCacheFile(
            cacheDir: File,
            assetPath: String,
            bytes: ByteArray
        ): File {
            cacheDir.mkdirs()
            val legacyName = assetPath.replace('/', '_')
            val dotIdx = legacyName.lastIndexOf('.')
            val stem = if (dotIdx > 0) legacyName.substring(0, dotIdx) else legacyName
            val ext = if (dotIdx > 0) legacyName.substring(dotIdx) else ""
            val hash = MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .take(8)
                .joinToString("") { "%02x".format(it) }
            val keepName = "${stem}_${hash}${ext}"
            cacheDir.listFiles()?.forEach { file ->
                val name = file.name
                val isStale = (name == legacyName || name.startsWith("${stem}_")) && name != keepName
                if (isStale) {
                    runCatching { file.delete() }
                }
            }
            val target = File(cacheDir, keepName)
            if (!target.exists() || target.length() != bytes.size.toLong()) {
                target.writeBytes(bytes)
            }
            return target
        }
    }
}
