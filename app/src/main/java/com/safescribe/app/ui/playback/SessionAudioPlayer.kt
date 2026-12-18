package com.safescribe.app.ui.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import com.safescribe.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class PlaybackState(
    val sessionId: String? = null,
    val isPreparing: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val errorMessage: String? = null
)

class SessionAudioPlayer(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null

    fun playOrToggle(sessionId: String, prepareFile: suspend () -> File?) {
        val current = _state.value
        if (current.sessionId == sessionId && mediaPlayer != null) {
            if (current.isPlaying) pause() else resume()
            return
        }
        playFrom(sessionId = sessionId, startMs = 0L, prepareFile = prepareFile)
    }

    fun playFrom(sessionId: String, startMs: Long, prepareFile: suspend () -> File?) {
        val current = _state.value
        if (current.sessionId == sessionId && mediaPlayer != null) {
            seekTo(startMs)
            if (!current.isPlaying) resume()
            return
        }

        val preservedSpeed = current.speed
        stop()
        _state.value = PlaybackState(sessionId = sessionId, isPreparing = true, speed = preservedSpeed)

        scope.launch {
            val file = withContext(Dispatchers.IO) {
                runCatching { prepareFile() }.getOrNull()
            }
            if (file == null || !file.exists()) {
                _state.value = PlaybackState(
                    sessionId = null,
                    speed = preservedSpeed,
                    errorMessage = context.getString(R.string.error_playback_prepare)
                )
                return@launch
            }
            withContext(Dispatchers.Main) {
                startPreparedFile(sessionId, file, startMs, preservedSpeed)
            }
        }
    }

    private fun startPreparedFile(sessionId: String, audioFile: File, startMs: Long, speed: Float) {
        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(audioFile.absolutePath)
                setOnCompletionListener {
                    progressJob?.cancel()
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        positionMs = _state.value.durationMs
                    )
                }
                prepare()
                if (startMs > 0L) {
                    seekTo(startMs.toInt().coerceIn(0, duration.coerceAtLeast(0)))
                }
                runCatching {
                    playbackParams = PlaybackParams().setSpeed(speed)
                }
                start()
            }
            mediaPlayer = player
            _state.value = PlaybackState(
                sessionId = sessionId,
                isPreparing = false,
                isPlaying = true,
                positionMs = startMs.coerceAtLeast(0L),
                durationMs = player.duration.toLong().coerceAtLeast(0L),
                speed = speed
            )
            startProgressTicker()
        } catch (t: Throwable) {
            releasePlayer()
            _state.value = PlaybackState(
                sessionId = null,
                speed = speed,
                errorMessage = context.getString(R.string.error_playback_failed, t.message ?: "audio")
            )
        }
    }

    fun cycleSpeed() {
        val speeds = listOf(1.0f, 1.25f, 1.5f, 2.0f)
        val cur = _state.value.speed
        val next = speeds[(speeds.indexOfFirst { it == cur } + 1) % speeds.size]
        _state.value = _state.value.copy(speed = next)
        mediaPlayer?.let { player ->
            runCatching {
                val wasPlaying = player.isPlaying
                player.playbackParams = PlaybackParams().setSpeed(next)
                if (!wasPlaying && player.isPlaying) {
                    player.pause()
                }
            }
        }
    }

    fun pause() {
        val player = mediaPlayer ?: return
        runCatching { if (player.isPlaying) player.pause() }
        progressJob?.cancel()
        _state.value = _state.value.copy(isPlaying = false)
    }

    fun resume() {
        val player = mediaPlayer ?: return
        runCatching {
            player.start()
            _state.value = _state.value.copy(isPlaying = true)
            startProgressTicker()
        }
    }

    fun seekTo(positionMs: Long) {
        val player = mediaPlayer ?: return
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(0L))
        runCatching {
            player.seekTo(clamped.toInt())
            _state.value = _state.value.copy(positionMs = clamped)
        }
    }

    fun skipBy(deltaMs: Long) {
        seekTo(_state.value.positionMs + deltaMs)
    }

    fun stop() {
        progressJob?.cancel()
        releasePlayer()
        _state.value = PlaybackState(speed = _state.value.speed)
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch(Dispatchers.Main) {
            while (isActive) {
                val player = mediaPlayer ?: break
                val playing = runCatching { player.isPlaying }.getOrDefault(false)
                val pos = runCatching { player.currentPosition.toLong() }.getOrDefault(0L)
                _state.value = _state.value.copy(isPlaying = playing, positionMs = pos)
                if (!playing) break
                delay(150L)
            }
        }
    }

    private fun releasePlayer() {
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
    }
}
