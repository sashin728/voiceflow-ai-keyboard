package com.voiceflow.keyboard.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.voiceflow.keyboard.data.db.RecordingEntity
import com.voiceflow.keyboard.data.db.VoiceFlowDatabase
import com.voiceflow.keyboard.data.model.RecordingStatus
import com.voiceflow.keyboard.util.NotificationHelper
import com.voiceflow.keyboard.util.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Dedicated microphone ForegroundService designed for reliable 15–60+ minute recordings.
 * Supports both standard MediaRecorder M4A/AAC capture and Whisper Boost mode (AudioRecord +
 * hardware AGC/NoiseSuppressor + real-time software gain limiter encoded to M4A/AAC).
 */
class VoiceRecordingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dao by lazy { VoiceFlowDatabase.getInstance(this).recordingDao() }
    private val coordinator by lazy { TranscriptionCoordinator.getInstance(this) }

    private var mediaRecorder: MediaRecorder? = null
    private var whisperRecorder: WhisperBoostRecorder? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var tickerJob: Job? = null

    @Volatile
    private var isRecording = false
    @Volatile
    private var whisperAmplitude = 0f
    private var activeRecordingId: Long = -1L
    private var activeAudioFile: File? = null
    private var activeWhisperBoost = false
    private var startedRealtimeMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val language = intent.getStringExtra(EXTRA_LANGUAGE) ?: "Hinglish"
                val tone = intent.getStringExtra(EXTRA_TONE) ?: "Clean"
                val whisperBoost = intent.getBooleanExtra(EXTRA_WHISPER_BOOST, false)
                startRecordingSession(language, tone, whisperBoost)
            }
            ACTION_STOP -> stopRecordingAndTranscribe()
            ACTION_CANCEL -> cancelRecordingAndDiscard()
            else -> {
                if (!isRecording) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startRecordingSession(language: String, tone: String, whisperBoost: Boolean) {
        if (isRecording) return

        val initialNotification = NotificationHelper.buildRecordingNotification(
            context = this,
            elapsedMs = 0L,
            targetLanguage = if (whisperBoost) "$language • Whisper" else language,
            tone = tone
        )
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            NotificationHelper.NOTIFICATION_ID_RECORDING,
            initialNotification,
            fgsType
        )

        if (!PermissionHelper.hasRecordAudioPermission(this)) {
            VoiceFlowController.setUiState(
                VoiceUiState.Failed(null, "Microphone permission required.")
            )
            stopForegroundAndSelf()
            return
        }

        activeWhisperBoost = whisperBoost
        whisperAmplitude = 0f

        serviceScope.launch {
            var tempFile: File? = null
            var insertedId: Long = -1L
            try {
                val recordingsDir = File(filesDir, RECORDINGS_DIR_NAME).apply { mkdirs() }
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val suffix = UUID.randomUUID().toString().take(6)
                val file = File(recordingsDir, "vf_${stamp}_$suffix.m4a")
                tempFile = file

                val now = System.currentTimeMillis()
                insertedId = dao.insert(
                    RecordingEntity(
                        audioFilePath = file.absolutePath,
                        createdAt = now,
                        durationMs = 0L,
                        targetLanguage = language,
                        tone = tone,
                        status = RecordingStatus.RECORDING,
                        whisperBoostUsed = whisperBoost
                    )
                )

                if (whisperBoost) {
                    val recorder = WhisperBoostRecorder(file) { amp ->
                        whisperAmplitude = amp
                    }
                    recorder.start()
                    whisperRecorder = recorder
                } else {
                    val recorder = createMediaRecorder().apply {
                        setAudioSource(MediaRecorder.AudioSource.MIC)
                        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                        setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                        setAudioSamplingRate(SAMPLE_RATE_HZ)
                        setAudioEncodingBitRate(BIT_RATE_BPS)
                        setAudioChannels(AUDIO_CHANNELS)
                        setOutputFile(file.absolutePath)
                        prepare()
                        start()
                    }
                    mediaRecorder = recorder
                }

                activeRecordingId = insertedId
                activeAudioFile = file
                startedRealtimeMs = SystemClock.elapsedRealtime()
                isRecording = true
                acquireWakeLock()

                VoiceFlowController.setUiState(
                    VoiceUiState.Recording(
                        recordingId = insertedId,
                        startedAtMs = now,
                        elapsedMs = 0L,
                        targetLanguage = language,
                        tone = tone,
                        amplitude = 0f
                    )
                )

                startTicker(insertedId, now, language, tone, whisperBoost)
            } catch (e: Exception) {
                releaseActiveRecorderSafely(abortOnly = true)
                releaseWakeLock()
                if (insertedId > 0L) {
                    dao.deleteById(insertedId)
                }
                tempFile?.delete()
                isRecording = false
                VoiceFlowController.setUiState(
                    VoiceUiState.Failed(null, "Could not start recording: ${e.message ?: "Mic busy"}")
                )
                withContext(Dispatchers.Main) {
                    stopForegroundAndSelf()
                }
            }
        }
    }

    private fun startTicker(
        recordingId: Long,
        startedAtMs: Long,
        language: String,
        tone: String,
        whisperBoost: Boolean
    ) {
        tickerJob?.cancel()
        tickerJob = serviceScope.launch {
            var lastNotificationSecond = -1L
            val notificationManager =
                getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            val displayLabel = if (whisperBoost) "$language • Whisper" else language
            while (isActive && isRecording) {
                val elapsedMs = (SystemClock.elapsedRealtime() - startedRealtimeMs).coerceAtLeast(0L)
                val normalizedAmp = if (whisperBoost) {
                    whisperAmplitude
                } else {
                    val rawAmp = try {
                        mediaRecorder?.maxAmplitude ?: 0
                    } catch (_: Exception) {
                        0
                    }
                    (rawAmp / 18000f).coerceIn(0f, 1f)
                }

                VoiceFlowController.setUiState(
                    VoiceUiState.Recording(
                        recordingId = recordingId,
                        startedAtMs = startedAtMs,
                        elapsedMs = elapsedMs,
                        targetLanguage = language,
                        tone = tone,
                        amplitude = normalizedAmp
                    )
                )

                val elapsedSecond = elapsedMs / 1000L
                if (elapsedSecond != lastNotificationSecond) {
                    lastNotificationSecond = elapsedSecond
                    val notif = NotificationHelper.buildRecordingNotification(
                        context = this@VoiceRecordingService,
                        elapsedMs = elapsedMs,
                        targetLanguage = displayLabel,
                        tone = tone
                    )
                    try {
                        notificationManager?.notify(NotificationHelper.NOTIFICATION_ID_RECORDING, notif)
                    } catch (_: SecurityException) {
                    }
                }

                delay(TICK_INTERVAL_MS)
            }
        }
    }

    private fun stopRecordingAndTranscribe() {
        if (!isRecording) {
            stopForegroundAndSelf()
            return
        }

        isRecording = false
        tickerJob?.cancel()
        tickerJob = null

        val recordingId = activeRecordingId
        val audioFile = activeAudioFile
        val elapsedMs = (SystemClock.elapsedRealtime() - startedRealtimeMs).coerceAtLeast(0L)

        serviceScope.launch {
            val stoppedCleanly = stopActiveRecorderSafely()
            releaseWakeLock()

            val validFile = audioFile != null && audioFile.exists() && audioFile.length() > 0L
            if (!stoppedCleanly || !validFile || recordingId <= 0L) {
                if (recordingId > 0L) {
                    if (validFile && elapsedMs >= 600L) {
                        dao.updateAfterStop(recordingId, elapsedMs, RecordingStatus.PENDING, null)
                        coordinator.startTranscriptionAsync(recordingId, deliverToIme = true)
                    } else {
                        dao.deleteById(recordingId)
                        audioFile?.delete()
                        VoiceFlowController.setUiState(
                            VoiceUiState.Failed(null, "Recording was too short. Please try again.")
                        )
                    }
                }
            } else {
                dao.updateAfterStop(
                    id = recordingId,
                    durationMs = elapsedMs,
                    status = RecordingStatus.PENDING,
                    errorMessage = null
                )
                coordinator.startTranscriptionAsync(
                    recordingId = recordingId,
                    deliverToIme = true,
                    updateKeyboardUi = true,
                    notifyWhenCopiedOutsideIme = true
                )
            }

            activeRecordingId = -1L
            activeAudioFile = null
            withContext(Dispatchers.Main) {
                stopForegroundAndSelf()
            }
        }
    }

    private fun cancelRecordingAndDiscard() {
        isRecording = false
        tickerJob?.cancel()
        tickerJob = null

        val recordingId = activeRecordingId
        val audioFile = activeAudioFile
        activeRecordingId = -1L
        activeAudioFile = null

        VoiceFlowController.setUiState(VoiceUiState.Cancelled)

        serviceScope.launch {
            releaseActiveRecorderSafely(abortOnly = true)
            releaseWakeLock()
            if (recordingId > 0L) {
                dao.deleteById(recordingId)
            }
            audioFile?.delete()
            delay(1200L)
            if (VoiceFlowController.uiState.value is VoiceUiState.Cancelled) {
                VoiceFlowController.setUiState(VoiceUiState.Idle)
            }
            withContext(Dispatchers.Main) {
                stopForegroundAndSelf()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(this)
        } else {
            MediaRecorder()
        }
    }

    private fun stopActiveRecorderSafely(): Boolean {
        val wRecorder = whisperRecorder
        if (wRecorder != null) {
            whisperRecorder = null
            return wRecorder.stop()
        }
        val recorder = mediaRecorder ?: return false
        mediaRecorder = null
        return try {
            recorder.stop()
            true
        } catch (_: RuntimeException) {
            false
        } finally {
            try {
                recorder.reset()
            } catch (_: Exception) {
            }
            try {
                recorder.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun releaseActiveRecorderSafely(abortOnly: Boolean) {
        val wRecorder = whisperRecorder
        if (wRecorder != null) {
            whisperRecorder = null
            if (abortOnly) wRecorder.abort() else wRecorder.stop()
        }
        val recorder = mediaRecorder ?: return
        mediaRecorder = null
        try {
            recorder.stop()
        } catch (_: Exception) {
        }
        try {
            recorder.reset()
        } catch (_: Exception) {
        }
        try {
            recorder.release()
        } catch (_: Exception) {
        }
    }

    private fun acquireWakeLock() {
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (wakeLock?.isHeld == true) return
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "VoiceFlowAI::RecordingWakeLock"
            ).apply {
                setReferenceCounted(false)
                acquire(3L * 60L * 60L * 1000L)
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        } finally {
            wakeLock = null
        }
    }

    private fun stopForegroundAndSelf() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (isRecording) {
            isRecording = false
            tickerJob?.cancel()
            val id = activeRecordingId
            val elapsedMs = (SystemClock.elapsedRealtime() - startedRealtimeMs).coerceAtLeast(0L)
            val file = activeAudioFile
            val wRecorder = whisperRecorder
            whisperRecorder = null
            wRecorder?.stop()
            releaseActiveRecorderSafely(abortOnly = false)
            releaseWakeLock()
            if (id > 0L && file != null && file.exists() && file.length() > 0L) {
                serviceScope.launch {
                    dao.updateAfterStop(
                        id,
                        elapsedMs,
                        RecordingStatus.FAILED,
                        "Recording stopped by system — audio saved. Tap Retry."
                    )
                }
            }
        } else {
            releaseActiveRecorderSafely(abortOnly = true)
            releaseWakeLock()
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.voiceflow.keyboard.action.START_RECORDING"
        const val ACTION_STOP = "com.voiceflow.keyboard.action.STOP_RECORDING"
        const val ACTION_CANCEL = "com.voiceflow.keyboard.action.CANCEL_RECORDING"
        const val EXTRA_LANGUAGE = "extra_language"
        const val EXTRA_TONE = "extra_tone"
        const val EXTRA_WHISPER_BOOST = "extra_whisper_boost"
        const val RECORDINGS_DIR_NAME = "recordings"

        private const val SAMPLE_RATE_HZ = 16_000
        private const val BIT_RATE_BPS = 32_000
        private const val AUDIO_CHANNELS = 1
        private const val TICK_INTERVAL_MS = 180L

        fun start(context: Context, language: String, tone: String, whisperBoost: Boolean = false) {
            val intent = Intent(context, VoiceRecordingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_LANGUAGE, language)
                putExtra(EXTRA_TONE, tone)
                putExtra(EXTRA_WHISPER_BOOST, whisperBoost)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, VoiceRecordingService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun cancel(context: Context) {
            val intent = Intent(context, VoiceRecordingService::class.java).apply {
                action = ACTION_CANCEL
            }
            context.startService(intent)
        }
    }
}
