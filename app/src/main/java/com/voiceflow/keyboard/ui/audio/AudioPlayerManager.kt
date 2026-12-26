package com.voiceflow.keyboard.ui.audio

import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class AudioPlaybackState(
    val recordingId: Long? = null,
    val isPlaying: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val error: String? = null
)

class AudioPlayerManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null

    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    fun togglePlayPause(recordingId: Long, filePath: String) {
        val current = _state.value
        if (current.recordingId == recordingId && mediaPlayer != null) {
            if (current.isPlaying) {
                pause()
            } else {
                resume()
            }
            return
        }

        stopAndRelease()
        val file = File(filePath)
        if (!file.exists() || file.length() == 0L) {
            _state.value = AudioPlaybackState(
                recordingId = recordingId,
                error = "Audio file not found."
            )
            return
        }

        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    progressJob?.cancel()
                    _state.value = _state.value.copy(
                        isPlaying = false,
                        positionMs = _state.value.durationMs
                    )
                }
                setOnErrorListener { _, _, _ ->
                    stopAndRelease()
                    _state.value = AudioPlaybackState(
                        recordingId = recordingId,
                        error = "Could not play audio file."
                    )
                    true
                }
                prepare()
                start()
            }
            mediaPlayer = player
            _state.value = AudioPlaybackState(
                recordingId = recordingId,
                isPlaying = true,
                positionMs = 0,
                durationMs = player.duration.coerceAtLeast(1)
            )
            startProgressTicker()
        } catch (e: Exception) {
            stopAndRelease()
            _state.value = AudioPlaybackState(
                recordingId = recordingId,
                error = e.message ?: "Playback failed."
            )
        }
    }

    fun seekTo(recordingId: Long, positionMs: Int) {
        val player = mediaPlayer ?: return
        if (_state.value.recordingId != recordingId) return
        val clamped = positionMs.coerceIn(0, _state.value.durationMs.coerceAtLeast(0))
        player.seekTo(clamped)
        _state.value = _state.value.copy(positionMs = clamped)
    }

    fun pause() {
        val player = mediaPlayer ?: return
        if (player.isPlaying) {
            player.pause()
        }
        progressJob?.cancel()
        _state.value = _state.value.copy(isPlaying = false, positionMs = player.currentPosition)
    }

    private fun resume() {
        val player = mediaPlayer ?: return
        if (_state.value.positionMs >= _state.value.durationMs - 150) {
            player.seekTo(0)
        }
        player.start()
        _state.value = _state.value.copy(isPlaying = true)
        startProgressTicker()
    }

    private fun startProgressTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val player = mediaPlayer ?: break
                if (player.isPlaying) {
                    _state.value = _state.value.copy(
                        positionMs = player.currentPosition,
                        durationMs = player.duration.coerceAtLeast(1)
                    )
                }
                delay(180L)
            }
        }
    }

    fun stopIfPlaying(recordingId: Long) {
        if (_state.value.recordingId == recordingId) {
            stopAndRelease()
        }
    }

    fun stopAndRelease() {
        progressJob?.cancel()
        progressJob = null
        mediaPlayer?.let { player ->
            try {
                if (player.isPlaying) player.stop()
            } catch (_: Exception) {
            }
            try {
                player.release()
            } catch (_: Exception) {
            }
        }
        mediaPlayer = null
        _state.value = AudioPlaybackState()
    }
}
