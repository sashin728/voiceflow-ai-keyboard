package com.voiceflow.keyboard

import android.app.Application
import com.voiceflow.keyboard.service.TranscriptionCoordinator
import com.voiceflow.keyboard.updater.UpdateCheckWorker
import com.voiceflow.keyboard.util.NotificationHelper

class VoiceFlowApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        TranscriptionCoordinator.getInstance(this).reconcileInterruptedOnStartup()
        UpdateCheckWorker.schedulePeriodic(this)
    }
}
