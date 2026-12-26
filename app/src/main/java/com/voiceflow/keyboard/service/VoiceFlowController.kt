package com.voiceflow.keyboard.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface VoiceUiState {
    data object Idle : VoiceUiState

    data class Recording(
        val recordingId: Long,
        val startedAtMs: Long,
        val elapsedMs: Long,
        val targetLanguage: String,
        val tone: String,
        val amplitude: Float = 0f
    ) : VoiceUiState

    data class Converting(
        val recordingId: Long,
        val targetLanguage: String,
        val tone: String
    ) : VoiceUiState

    data class Success(
        val recordingId: Long,
        val message: String,
        val insertedIntoField: Boolean
    ) : VoiceUiState

    data class Failed(
        val recordingId: Long?,
        val message: String
    ) : VoiceUiState

    data object Cancelled : VoiceUiState
}

/**
 * Process-wide state bridge connecting VoiceRecordingService, TranscriptionCoordinator,
 * VoiceFlowImeService, and the Jetpack Compose companion app.
 */
object VoiceFlowController {

    private val _uiState = MutableStateFlow<VoiceUiState>(VoiceUiState.Idle)
    val uiState: StateFlow<VoiceUiState> = _uiState.asStateFlow()

    @Volatile
    private var imeTextCommitter: ((String) -> Boolean)? = null

    fun setUiState(state: VoiceUiState) {
        _uiState.value = state
    }

    fun registerImeCommitter(committer: (String) -> Boolean) {
        imeTextCommitter = committer
    }

    fun unregisterImeCommitter(committer: (String) -> Boolean) {
        if (imeTextCommitter === committer) {
            imeTextCommitter = null
        }
    }

    fun tryCommitToActiveIme(text: String): Boolean {
        val committer = imeTextCommitter ?: return false
        return try {
            committer(text)
        } catch (_: Exception) {
            false
        }
    }
}
