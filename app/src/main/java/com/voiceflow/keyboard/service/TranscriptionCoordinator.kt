package com.voiceflow.keyboard.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.voiceflow.keyboard.data.db.VoiceFlowDatabase
import com.voiceflow.keyboard.data.gemini.GeminiApiClient
import com.voiceflow.keyboard.data.model.RecordingStatus
import com.voiceflow.keyboard.data.model.RecordingType
import com.voiceflow.keyboard.data.prefs.AppPreferences
import com.voiceflow.keyboard.util.ClipboardHelper
import com.voiceflow.keyboard.util.NotificationHelper
import com.voiceflow.keyboard.worker.RetryPendingRecordingsWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

/**
 * Coordinates Gemini API transcription and Meeting Notes summarization jobs with save-first
 * persistence, in-flight deduplication, clipboard fallback, notifications, and WorkManager retries.
 */
class TranscriptionCoordinator(context: Context) {

    private val appContext = context.applicationContext
    private val dao = VoiceFlowDatabase.getInstance(appContext).recordingDao()
    private val prefs = AppPreferences.getInstance(appContext)
    private val geminiClient = GeminiApiClient()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val inFlightIds: MutableSet<Long> = Collections.synchronizedSet(mutableSetOf())

    fun startTranscriptionAsync(
        recordingId: Long,
        deliverToIme: Boolean = true,
        updateKeyboardUi: Boolean = true,
        notifyWhenCopiedOutsideIme: Boolean = true
    ) {
        scope.launch {
            transcribeRecording(
                recordingId = recordingId,
                deliverToIme = deliverToIme,
                updateKeyboardUi = updateKeyboardUi,
                notifyWhenCopiedOutsideIme = notifyWhenCopiedOutsideIme
            )
        }
    }

    fun reconvertAsync(
        recordingId: Long,
        newTargetLanguage: String,
        newTone: String,
        onComplete: ((Result<String>) -> Unit)? = null
    ) {
        scope.launch {
            val cleanedLang = newTargetLanguage.trim()
            dao.prepareForReconvert(recordingId, cleanedLang, newTone)
            val result = transcribeRecording(
                recordingId = recordingId,
                deliverToIme = false,
                updateKeyboardUi = false,
                notifyWhenCopiedOutsideIme = false
            )
            withContext(Dispatchers.Main) {
                onComplete?.invoke(result)
            }
        }
    }

    fun retryAllFailedAsync() {
        scope.launch {
            val items = dao.getPendingAndFailed()
            for (item in items) {
                transcribeRecording(
                    recordingId = item.id,
                    deliverToIme = false,
                    updateKeyboardUi = false,
                    notifyWhenCopiedOutsideIme = true
                )
            }
        }
    }

    suspend fun transcribeRecording(
        recordingId: Long,
        deliverToIme: Boolean,
        updateKeyboardUi: Boolean,
        notifyWhenCopiedOutsideIme: Boolean
    ): Result<String> {
        if (!inFlightIds.add(recordingId)) {
            return Result.failure(IllegalStateException("Recording is already being processed."))
        }

        try {
            val record = dao.getById(recordingId)
                ?: return Result.failure(IllegalStateException("Recording not found."))

            val isMeeting = record.entryType == RecordingType.MEETING
            val audioFile = File(record.audioFilePath)
            if (!audioFile.exists() || audioFile.length() == 0L) {
                val msg = "Audio file missing or empty."
                dao.updateStatus(recordingId, RecordingStatus.FAILED, msg)
                if (updateKeyboardUi) {
                    VoiceFlowController.setUiState(VoiceUiState.Failed(recordingId, msg, record.entryType))
                }
                return Result.failure(IllegalStateException(msg))
            }

            val apiKey = prefs.getApiKey()
            if (apiKey.isBlank()) {
                val msg = "Gemini API key missing — add it in Settings."
                dao.updateStatus(recordingId, RecordingStatus.FAILED, msg)
                if (updateKeyboardUi) {
                    VoiceFlowController.setUiState(VoiceUiState.Failed(recordingId, msg, record.entryType))
                }
                return Result.failure(IllegalStateException(msg))
            }

            dao.updateStatus(recordingId, RecordingStatus.PROCESSING, null)
            if (updateKeyboardUi) {
                VoiceFlowController.setUiState(
                    VoiceUiState.Converting(
                        recordingId = recordingId,
                        targetLanguage = record.targetLanguage,
                        tone = record.tone,
                        entryType = record.entryType
                    )
                )
            }

            val model = prefs.getSelectedModel()

            if (isMeeting) {
                val notes = geminiClient.summarizeMeetingAudio(
                    apiKey = apiKey,
                    model = model,
                    audioFile = audioFile,
                    targetLanguage = record.targetLanguage,
                    whisperBoostUsed = record.whisperBoostUsed
                )
                if (notes.summary.isBlank() && notes.transcript.isBlank()) {
                    val msg = "No clear speech detected — tap Retry to try again."
                    dao.updateStatus(recordingId, RecordingStatus.FAILED, msg)
                    return Result.failure(IllegalStateException(msg))
                }

                val resolvedTitle = record.meetingTitle?.takeIf { it.isNotBlank() } ?: notes.title
                dao.markMeetingCompleted(
                    id = recordingId,
                    meetingTitle = resolvedTitle,
                    summary = notes.summary,
                    keyPoints = notes.keyPoints.joinToString("\n"),
                    actionItems = notes.actionItems.joinToString("\n"),
                    transcript = notes.transcript,
                    targetLanguage = record.targetLanguage
                )

                if (notifyWhenCopiedOutsideIme) {
                    NotificationHelper.showMeetingReadyNotification(appContext, resolvedTitle, notes.summary)
                }
                return Result.success(notes.summary)
            }

            // Standard Dictation pipeline
            val result = geminiClient.transcribeAudio(
                apiKey = apiKey,
                model = model,
                audioFile = audioFile,
                targetLanguage = record.targetLanguage,
                tone = record.tone,
                whisperBoostUsed = record.whisperBoostUsed
            )

            val transcript = result.text.trim()
            if (transcript.isEmpty()) {
                val msg = "No clear speech detected — tap Retry to try again."
                dao.updateStatus(recordingId, RecordingStatus.FAILED, msg)
                if (updateKeyboardUi) {
                    VoiceFlowController.setUiState(VoiceUiState.Failed(recordingId, msg, record.entryType))
                }
                return Result.failure(IllegalStateException(msg))
            }

            dao.markCompleted(
                id = recordingId,
                transcript = transcript,
                targetLanguage = record.targetLanguage,
                tone = record.tone
            )

            val styledTranscript = com.voiceflow.keyboard.ime.UnicodeFontTransformer.transform(
                transcript,
                prefs.getActiveFontStyle()
            )

            val autoCopy = prefs.isAutoCopyToClipboardEnabled()
            var insertedIntoField = false
            if (deliverToIme) {
                insertedIntoField = withContext(Dispatchers.Main) {
                    VoiceFlowController.tryCommitToActiveIme(styledTranscript)
                }
            }

            val shouldCopyToClipboard = autoCopy || (deliverToIme && !insertedIntoField)
            if (shouldCopyToClipboard) {
                withContext(Dispatchers.Main) {
                    ClipboardHelper.copyText(appContext, styledTranscript)
                }
            }

            if (deliverToIme && !insertedIntoField && notifyWhenCopiedOutsideIme) {
                NotificationHelper.showTranscriptCopiedNotification(appContext, styledTranscript)
            } else if (!deliverToIme && notifyWhenCopiedOutsideIme && shouldCopyToClipboard) {
                NotificationHelper.showTranscriptCopiedNotification(appContext, styledTranscript)
            }

            if (updateKeyboardUi) {
                val statusMsg = if (insertedIntoField) {
                    "Inserted & saved"
                } else {
                    "Copied to clipboard & saved"
                }
                VoiceFlowController.setUiState(
                    VoiceUiState.Success(recordingId, statusMsg, insertedIntoField, record.entryType)
                )
                scope.launch {
                    delay(2600L)
                    val current = VoiceFlowController.uiState.value
                    if (current is VoiceUiState.Success && current.recordingId == recordingId) {
                        VoiceFlowController.setUiState(VoiceUiState.Idle)
                    }
                }
            }

            return Result.success(transcript)
        } catch (e: Exception) {
            // Never delete audio on failure! Keep safely marked FAILED for 1-tap retry.
            val errMsg = (e.message ?: "Conversion failed — check internet and tap Retry.")
                .take(240)
            dao.updateStatus(recordingId, RecordingStatus.FAILED, errMsg)
            if (updateKeyboardUi) {
                VoiceFlowController.setUiState(VoiceUiState.Failed(recordingId, errMsg))
            }
            if (prefs.isAutoRetryEnabled()) {
                scheduleRetryWorker(appContext)
            }
            return Result.failure(e)
        } finally {
            inFlightIds.remove(recordingId)
        }
    }

    fun reconcileInterruptedOnStartup() {
        scope.launch {
            val staleRecordings = dao.getStaleRecordings()
            for (item in staleRecordings) {
                val file = File(item.audioFilePath)
                if (file.exists() && file.length() > 0L) {
                    dao.updateStatus(
                        item.id,
                        RecordingStatus.FAILED,
                        "Recording interrupted — audio saved. Tap Retry."
                    )
                } else {
                    dao.deleteById(item.id)
                }
            }

            val staleProcessing = dao.getStaleProcessing()
            for (item in staleProcessing) {
                dao.updateStatus(
                    item.id,
                    RecordingStatus.PENDING,
                    "Interrupted while processing — queued to retry."
                )
            }

            if (prefs.isAutoRetryEnabled() && (staleProcessing.isNotEmpty() || dao.getPendingAndFailed().isNotEmpty())) {
                scheduleRetryWorker(appContext)
            }
        }
    }

    companion object {
        private const val UNIQUE_RETRY_WORK = "vaaniflow_retry_pending_recordings"

        @Volatile
        private var INSTANCE: TranscriptionCoordinator? = null

        fun getInstance(context: Context): TranscriptionCoordinator {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: TranscriptionCoordinator(context.applicationContext).also { INSTANCE = it }
            }
        }

        fun scheduleRetryWorker(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<RetryPendingRecordingsWorker>()
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_RETRY_WORK, ExistingWorkPolicy.KEEP, request)
        }
    }
}
