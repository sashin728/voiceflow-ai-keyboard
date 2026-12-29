package com.voiceflow.keyboard.util

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.voiceflow.keyboard.R
import com.voiceflow.keyboard.data.model.RecordingType
import com.voiceflow.keyboard.service.VoiceRecordingService
import com.voiceflow.keyboard.ui.MainActivity
import com.voiceflow.keyboard.updater.AppUpdateInfo

object NotificationHelper {
    const val CHANNEL_RECORDING = "vaaniflow_recording_channel"
    const val CHANNEL_TRANSCRIPT = "vaaniflow_transcript_channel"
    const val CHANNEL_TRANSLATION = "vaaniflow_translation_channel"
    const val CHANNEL_UPDATES = "vaaniflow_updates_channel"
    const val NOTIFICATION_ID_RECORDING = 1001
    const val NOTIFICATION_ID_TRANSCRIPT = 1002
    const val NOTIFICATION_ID_MEETING = 1003
    const val NOTIFICATION_ID_UPDATE = 1004

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val recordingChannel = NotificationChannel(
            CHANNEL_RECORDING,
            context.getString(R.string.notif_channel_recording_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notif_channel_recording_desc)
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
        }

        val transcriptChannel = NotificationChannel(
            CHANNEL_TRANSCRIPT,
            context.getString(R.string.notif_channel_transcript_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notif_channel_transcript_desc)
            setShowBadge(true)
        }

        val translationChannel = NotificationChannel(
            CHANNEL_TRANSLATION,
            context.getString(R.string.notif_channel_translation_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notif_channel_translation_desc)
            setShowBadge(true)
        }

        val updatesChannel = NotificationChannel(
            CHANNEL_UPDATES,
            context.getString(R.string.notif_channel_updates_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notif_channel_updates_desc)
            setShowBadge(true)
        }

        manager.createNotificationChannel(recordingChannel)
        manager.createNotificationChannel(transcriptChannel)
        manager.createNotificationChannel(translationChannel)
        manager.createNotificationChannel(updatesChannel)
    }

    fun buildRecordingNotification(
        context: Context,
        elapsedMs: Long,
        targetLanguage: String,
        tone: String,
        entryType: String = RecordingType.DICTATION,
        isPaused: Boolean = false
    ): Notification {
        ensureChannels(context)

        val isMeeting = entryType == RecordingType.MEETING
        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(
                MainActivity.EXTRA_OPEN_TAB,
                if (isMeeting) MainActivity.TAB_MEETING else MainActivity.TAB_HISTORY
            )
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseResumeIntent = Intent(context, VoiceRecordingService::class.java).apply {
            action = if (isPaused) VoiceRecordingService.ACTION_RESUME else VoiceRecordingService.ACTION_PAUSE
        }
        val pauseResumePendingIntent = PendingIntent.getService(
            context,
            4,
            pauseResumeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(context, VoiceRecordingService::class.java).apply {
            action = VoiceRecordingService.ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(context, VoiceRecordingService::class.java).apply {
            action = VoiceRecordingService.ACTION_CANCEL
        }
        val cancelPendingIntent = PendingIntent.getService(
            context,
            2,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val formattedTime = FormatUtils.formatDuration(elapsedMs)
        val baseTitle = if (isMeeting) {
            context.getString(R.string.notif_meeting_title)
        } else {
            context.getString(R.string.notif_recording_title)
        }
        val title = if (isPaused) {
            "$baseTitle • $formattedTime (${context.getString(R.string.notif_paused_suffix)})"
        } else {
            "$baseTitle • $formattedTime"
        }

        val subtitle = if (isMeeting) {
            "Summary language: $targetLanguage"
        } else {
            "Auto-Detect → $targetLanguage ($tone)"
        }

        return NotificationCompat.Builder(context, CHANNEL_RECORDING)
            .setSmallIcon(R.drawable.ic_notification_mic)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPendingIntent)
            .addAction(
                0,
                context.getString(if (isPaused) R.string.notif_action_resume else R.string.notif_action_pause),
                pauseResumePendingIntent
            )
            .addAction(
                0,
                context.getString(R.string.notif_action_stop),
                stopPendingIntent
            )
            .addAction(
                0,
                context.getString(R.string.notif_action_cancel),
                cancelPendingIntent
            )
            .build()
    }

    fun showTranscriptCopiedNotification(context: Context, transcript: String) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val openHistoryIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_HISTORY)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            3,
            openHistoryIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val preview = transcript.trim().take(180)
        val notification = NotificationCompat.Builder(context, CHANNEL_TRANSCRIPT)
            .setSmallIcon(R.drawable.ic_notification_mic)
            .setContentTitle(context.getString(R.string.notif_transcript_ready_title))
            .setContentText(preview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_TRANSCRIPT, notification)
        } catch (_: SecurityException) {
        }
    }

    fun showMeetingReadyNotification(context: Context, title: String, summary: String) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val openMeetingIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_MEETING)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            5,
            openMeetingIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val preview = "$title — ${summary.trim()}".take(200)
        val notification = NotificationCompat.Builder(context, CHANNEL_TRANSCRIPT)
            .setSmallIcon(R.drawable.ic_notification_mic)
            .setContentTitle(context.getString(R.string.notif_meeting_ready_title))
            .setContentText(preview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_MEETING, notification)
        } catch (_: SecurityException) {
        }
    }

    fun showTranslatedMessageNotification(
        context: Context,
        appLabel: String,
        sender: String,
        translatedText: String,
        targetLanguage: String,
        notificationId: Int
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val preview = translatedText.trim().take(260)
        val notification = NotificationCompat.Builder(context, CHANNEL_TRANSLATION)
            .setSmallIcon(R.drawable.ic_notification_mic)
            .setContentTitle("$sender ($appLabel → $targetLanguage)")
            .setContentText(preview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
        }
    }

    fun showUpdateAvailableNotification(context: Context, info: AppUpdateInfo) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val openUpdateIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_UPDATE_DIALOG, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            6,
            openUpdateIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = "VaaniFlow v${info.versionName} Available"
        val body = "VaaniFlow v${info.versionName} Available — Tap to update (your API key & history stay safe)"
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_notification_mic)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_UPDATE, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun canPostNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}
