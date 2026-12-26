package com.voiceflow.keyboard.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.voiceflow.keyboard.data.db.VoiceFlowDatabase
import com.voiceflow.keyboard.data.prefs.AppPreferences
import com.voiceflow.keyboard.service.TranscriptionCoordinator

class RetryPendingRecordingsWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = AppPreferences.getInstance(applicationContext)
        if (!prefs.isAutoRetryEnabled()) {
            return Result.success()
        }
        if (prefs.getApiKey().isBlank()) {
            return Result.success()
        }

        val dao = VoiceFlowDatabase.getInstance(applicationContext).recordingDao()
        val coordinator = TranscriptionCoordinator.getInstance(applicationContext)
        val pending = dao.getPendingAndFailed()

        var anyTransientFailure = false
        for (item in pending) {
            val outcome = coordinator.transcribeRecording(
                recordingId = item.id,
                deliverToIme = false,
                updateKeyboardUi = false,
                notifyWhenCopiedOutsideIme = true
            )
            if (outcome.isFailure) {
                anyTransientFailure = true
            }
        }

        return if (anyTransientFailure && runAttemptCount < MAX_AUTO_RETRIES) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        private const val MAX_AUTO_RETRIES = 3
    }
}
