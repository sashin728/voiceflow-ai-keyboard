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
import com.voiceflow.keyboard.service.VoiceRecordingService
import com.voiceflow.keyboard.ui.MainActivity

object NotificationHelper {
    const val CHANNEL_RECORDING = "voiceflow_recording_channel"
    const val CHANNEL_TRANSCRIPT = "voiceflow_transcript_channel"
    const val NOTIFICATION_ID_RECORDING = 1001
    const val NOTIFICATION_ID_TRANSCRIPT = 1002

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

        manager.createNotificationChannel(recordingChannel)
        manager.createNotificationChannel(transcriptChannel)
    }

    fun buildRecordingNotification(
        context: Context,
        elapsedMs: Long,
        targetLanguage: String,
        tone: String
    ): Notification {
        ensureChannels(context)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_HISTORY)
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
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
        return NotificationCompat.Builder(context, CHANNEL_RECORDING)
            .setSmallIcon(R.drawable.ic_notification_mic)
            .setContentTitle("${context.getString(R.string.notif_recording_title)} • $formattedTime")
            .setContentText("Auto-Detect → $targetLanguage ($tone)")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentPendingIntent)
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
            // Ignored when POST_NOTIFICATIONS is revoked at runtime.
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
