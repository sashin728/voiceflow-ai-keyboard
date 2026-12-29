package com.voiceflow.keyboard.util

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import com.voiceflow.keyboard.ime.VoiceFlowImeService
import com.voiceflow.keyboard.translator.IncomingMessageListenerService
import com.voiceflow.keyboard.translator.ScreenTranslateAccessibilityService

object PermissionHelper {

    fun hasRecordAudioPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isVoiceFlowImeEnabled(context: Context): Boolean {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ?: return false
        val expectedPackage = context.packageName
        val expectedClass = VoiceFlowImeService::class.java.name
        return imm.enabledInputMethodList.any { info ->
            info.packageName == expectedPackage && info.serviceName == expectedClass
        }
    }

    fun isVoiceFlowImeSelected(context: Context): Boolean {
        val defaultIme = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.DEFAULT_INPUT_METHOD
        ) ?: return false
        val pkg = context.packageName
        return defaultIme.startsWith("$pkg/") &&
            (defaultIme.endsWith(VoiceFlowImeService::class.java.name) ||
                defaultIme.endsWith(".ime.VoiceFlowImeService"))
    }

    fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expected = ComponentName(context, ScreenTranslateAccessibilityService::class.java).flattenToString()
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.split(':')
            .any { it.equals(expected, ignoreCase = true) || it.endsWith("/${ScreenTranslateAccessibilityService::class.java.name}") }
    }

    fun isNotificationListenerEnabled(context: Context): Boolean {
        val expected = ComponentName(context, IncomingMessageListenerService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        ) ?: return false
        return enabled.split(':')
            .any { it.equals(expected, ignoreCase = true) || it.endsWith("/${IncomingMessageListenerService::class.java.name}") }
    }
}
