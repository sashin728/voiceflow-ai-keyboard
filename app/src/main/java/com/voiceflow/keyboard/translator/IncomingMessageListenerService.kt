package com.voiceflow.keyboard.translator

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.voiceflow.keyboard.data.gemini.GeminiApiClient
import com.voiceflow.keyboard.data.prefs.AppPreferences
import com.voiceflow.keyboard.util.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Optional NotificationListenerService that auto-translates incoming WhatsApp, WhatsApp Business,
 * Instagram, and Facebook Messenger messages into the user's selected Reading Language and posts
 * a clean translated preview notification.
 */
class IncomingMessageListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val geminiClient = GeminiApiClient()
    private val prefs by lazy { AppPreferences.getInstance(this) }

    // Bounded in-memory deduplication so notification updates don't trigger repeated API calls.
    private val recentKeys = object : LinkedHashMap<String, Long>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
            return size > 40
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        val appLabel = SUPPORTED_PACKAGES[pkg] ?: return
        if (pkg == packageName) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        if (!prefs.isNotificationTranslateEnabled()) return
        val apiKey = prefs.getApiKey()
        if (apiKey.isBlank()) return

        val extras = notification.extras ?: return
        val sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val messageText = (
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            )?.toString()?.trim().orEmpty()

        if (messageText.length < 2 || messageText.equals("Checking for new messages", true)) return

        val readingLang = prefs.getReadingLanguage()
        val dedupeKey = "$pkg|$sender|$messageText|$readingLang"
        synchronized(recentKeys) {
            if (recentKeys.containsKey(dedupeKey)) return
            recentKeys[dedupeKey] = System.currentTimeMillis()
        }

        val model = prefs.getSelectedModel()
        scope.launch {
            try {
                val translated = geminiClient.translateText(
                    apiKey = apiKey,
                    model = model,
                    sourceText = messageText,
                    targetLanguage = readingLang
                )
                if (translated.isNotBlank()) {
                    NotificationHelper.showTranslatedMessageNotification(
                        context = this@IncomingMessageListenerService,
                        appLabel = appLabel,
                        sender = sender.ifBlank { "New message" },
                        translatedText = translated,
                        targetLanguage = readingLang,
                        notificationId = 2000 + (dedupeKey.hashCode() and 0x0FFF)
                    )
                }
            } catch (_: Exception) {
                // Silent failure for background notification preview; never disrupt user.
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        val SUPPORTED_PACKAGES: Map<String, String> = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp Business",
            "com.instagram.android" to "Instagram",
            "com.facebook.orca" to "Messenger"
        )
    }
}
