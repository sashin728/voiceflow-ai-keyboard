package com.voiceflow.keyboard.data.prefs

import android.content.Context
import com.voiceflow.keyboard.data.model.OutputModes
import com.voiceflow.keyboard.data.model.OutputTone
import com.voiceflow.keyboard.ime.KeyboardMode
import com.voiceflow.keyboard.ime.UnicodeFontStyle
import com.voiceflow.keyboard.updater.AppUpdateInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

data class AppSettingsSnapshot(
    val apiKeyConfigured: Boolean = false,
    val selectedModel: String = OutputModes.DEFAULT_MODEL,
    val defaultOutputLanguage: String = OutputModes.DEFAULT_LANGUAGE,
    val defaultTone: String = OutputModes.DEFAULT_TONE,
    val activeLanguage: String = OutputModes.DEFAULT_LANGUAGE,
    val activeTone: String = OutputModes.DEFAULT_TONE,
    val recentCustomLanguages: List<String> = emptyList(),
    val autoRetryEnabled: Boolean = true,
    val autoCopyToClipboard: Boolean = true,
    val defaultWhisperBoost: Boolean = false,
    val activeWhisperBoost: Boolean = false,
    val defaultKeyboardView: KeyboardMode = KeyboardMode.VOICE,
    val autoCorrectEnabled: Boolean = false,
    val activeFontStyle: UnicodeFontStyle = UnicodeFontStyle.NORMAL,
    val screenTranslateBubbleEnabled: Boolean = false,
    val notificationTranslateEnabled: Boolean = false,
    val readingLanguage: String = DEFAULT_READING_LANGUAGE,
    val availableUpdate: AppUpdateInfo? = null,
    val notifiedUpdateVersionCode: Int = 0,
    val dismissedUpdateVersionCode: Int = 0,
    val lastUpdateCheckMs: Long = 0L
) {
    companion object {
        const val DEFAULT_READING_LANGUAGE = "Hindi"
    }
}

class AppPreferences(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val secureKeyStore = SecureKeyStore(appContext)

    @Volatile
    private var cachedActiveLanguage: String? = null

    @Volatile
    private var cachedActiveTone: String? = null

    private val _settingsFlow = MutableStateFlow(readSnapshot())
    val settingsFlow: StateFlow<AppSettingsSnapshot> = _settingsFlow.asStateFlow()

    fun getApiKey(): String = secureKeyStore.getApiKey()

    fun setApiKey(apiKey: String) {
        secureKeyStore.saveApiKey(apiKey)
        refreshSnapshot()
    }

    fun getSelectedModel(): String {
        val stored = prefs.getString(KEY_MODEL, OutputModes.DEFAULT_MODEL)?.trim()
        return if (stored.isNullOrEmpty()) OutputModes.DEFAULT_MODEL else stored
    }

    fun setSelectedModel(model: String) {
        val cleaned = model.trim().ifEmpty { OutputModes.DEFAULT_MODEL }
        prefs.edit().putString(KEY_MODEL, cleaned).apply()
        refreshSnapshot()
    }

    fun getDefaultOutputLanguage(): String =
        prefs.getString(KEY_DEFAULT_LANGUAGE, OutputModes.DEFAULT_LANGUAGE)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: OutputModes.DEFAULT_LANGUAGE

    fun setDefaultOutputLanguage(language: String) {
        val cleaned = language.trim().ifEmpty { OutputModes.DEFAULT_LANGUAGE }
        cachedActiveLanguage = cleaned
        prefs.edit()
            .putString(KEY_DEFAULT_LANGUAGE, cleaned)
            .putString(KEY_ACTIVE_LANGUAGE, cleaned)
            .commit()
        if (!OutputModes.ALL_PRESETS.any { it.id.equals(cleaned, ignoreCase = true) }) {
            addRecentCustomLanguage(cleaned)
        } else {
            refreshSnapshot()
        }
    }

    fun getDefaultTone(): String =
        OutputTone.fromKey(prefs.getString(KEY_DEFAULT_TONE, OutputModes.DEFAULT_TONE)).key

    fun setDefaultTone(tone: String) {
        val normalized = OutputTone.fromKey(tone).key
        cachedActiveTone = normalized
        prefs.edit()
            .putString(KEY_DEFAULT_TONE, normalized)
            .putString(KEY_ACTIVE_TONE, normalized)
            .commit()
        refreshSnapshot()
    }

    fun getActiveLanguage(): String {
        val mem = cachedActiveLanguage
        if (!mem.isNullOrBlank()) return mem
        val stored = prefs.getString(KEY_ACTIVE_LANGUAGE, getDefaultOutputLanguage())
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: getDefaultOutputLanguage()
        cachedActiveLanguage = stored
        return stored
    }

    fun setActiveLanguage(language: String) {
        val cleaned = language.trim().ifEmpty { OutputModes.DEFAULT_LANGUAGE }
        cachedActiveLanguage = cleaned
        // Synchronous commit guarantees immediate language lock before FGS or Gemini calls start.
        prefs.edit().putString(KEY_ACTIVE_LANGUAGE, cleaned).commit()
        if (!OutputModes.ALL_PRESETS.any { it.id.equals(cleaned, ignoreCase = true) }) {
            addRecentCustomLanguage(cleaned)
        } else {
            refreshSnapshot()
        }
    }

    fun getActiveTone(): String {
        val mem = cachedActiveTone
        if (!mem.isNullOrBlank()) return mem
        val stored = OutputTone.fromKey(prefs.getString(KEY_ACTIVE_TONE, getDefaultTone())).key
        cachedActiveTone = stored
        return stored
    }

    fun setActiveTone(tone: String) {
        val normalized = OutputTone.fromKey(tone).key
        cachedActiveTone = normalized
        prefs.edit().putString(KEY_ACTIVE_TONE, normalized).commit()
        refreshSnapshot()
    }

    fun getRecentCustomLanguages(): List<String> {
        val raw = prefs.getString(KEY_RECENT_CUSTOM_LANGUAGES, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val value = array.optString(i).trim()
                    if (value.isNotEmpty()) add(value)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addRecentCustomLanguage(language: String) {
        val cleaned = language.trim()
        if (cleaned.isEmpty()) return
        val updated = (listOf(cleaned) + getRecentCustomLanguages()
            .filterNot { it.equals(cleaned, ignoreCase = true) })
            .take(MAX_CUSTOM_LANGUAGES)
        val json = JSONArray().apply { updated.forEach { put(it) } }.toString()
        prefs.edit().putString(KEY_RECENT_CUSTOM_LANGUAGES, json).apply()
        refreshSnapshot()
    }

    fun isAutoRetryEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_RETRY, true)

    fun setAutoRetryEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_RETRY, enabled).apply()
        refreshSnapshot()
    }

    fun isAutoCopyToClipboardEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_COPY, true)

    fun setAutoCopyToClipboardEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_COPY, enabled).apply()
        refreshSnapshot()
    }

    fun isDefaultWhisperBoostEnabled(): Boolean = prefs.getBoolean(KEY_DEFAULT_WHISPER_BOOST, false)

    fun setDefaultWhisperBoostEnabled(enabled: Boolean) {
        prefs.edit()
            .putBoolean(KEY_DEFAULT_WHISPER_BOOST, enabled)
            .putBoolean(KEY_ACTIVE_WHISPER_BOOST, enabled)
            .apply()
        refreshSnapshot()
    }

    fun isActiveWhisperBoostEnabled(): Boolean =
        prefs.getBoolean(KEY_ACTIVE_WHISPER_BOOST, isDefaultWhisperBoostEnabled())

    fun setActiveWhisperBoostEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ACTIVE_WHISPER_BOOST, enabled).commit()
        refreshSnapshot()
    }

    fun getDefaultKeyboardView(): KeyboardMode {
        val stored = prefs.getString(KEY_DEFAULT_KEYBOARD_VIEW, KeyboardMode.VOICE.name)
        return if (stored == KeyboardMode.TYPING.name) KeyboardMode.TYPING else KeyboardMode.VOICE
    }

    fun setDefaultKeyboardView(mode: KeyboardMode) {
        prefs.edit().putString(KEY_DEFAULT_KEYBOARD_VIEW, mode.name).apply()
        refreshSnapshot()
    }

    fun isAutoCorrectEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_CORRECT, false)

    fun setAutoCorrectEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CORRECT, enabled).apply()
        refreshSnapshot()
    }

    fun getActiveFontStyle(): UnicodeFontStyle =
        UnicodeFontStyle.fromKey(prefs.getString(KEY_ACTIVE_FONT_STYLE, UnicodeFontStyle.NORMAL.key))

    fun setActiveFontStyle(style: UnicodeFontStyle) {
        prefs.edit().putString(KEY_ACTIVE_FONT_STYLE, style.key).commit()
        refreshSnapshot()
    }

    fun isScreenTranslateBubbleEnabled(): Boolean =
        prefs.getBoolean(KEY_SCREEN_TRANSLATE_BUBBLE, false)

    fun setScreenTranslateBubbleEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SCREEN_TRANSLATE_BUBBLE, enabled).commit()
        refreshSnapshot()
    }

    fun isNotificationTranslateEnabled(): Boolean =
        prefs.getBoolean(KEY_NOTIFICATION_TRANSLATE, false)

    fun setNotificationTranslateEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFICATION_TRANSLATE, enabled).commit()
        refreshSnapshot()
    }

    fun getReadingLanguage(): String =
        prefs.getString(KEY_READING_LANGUAGE, AppSettingsSnapshot.DEFAULT_READING_LANGUAGE)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: AppSettingsSnapshot.DEFAULT_READING_LANGUAGE

    fun setReadingLanguage(language: String) {
        val cleaned = language.trim().ifEmpty { AppSettingsSnapshot.DEFAULT_READING_LANGUAGE }
        prefs.edit().putString(KEY_READING_LANGUAGE, cleaned).commit()
        refreshSnapshot()
    }

    fun getAvailableUpdate(): AppUpdateInfo? {
        val code = prefs.getInt(KEY_UPDATE_VERSION_CODE, 0)
        val name = prefs.getString(KEY_UPDATE_VERSION_NAME, "").orEmpty().trim()
        val url = prefs.getString(KEY_UPDATE_DOWNLOAD_URL, "").orEmpty().trim()
        val changelog = prefs.getString(KEY_UPDATE_CHANGELOG, "").orEmpty().trim()
        return if (code > 0 && name.isNotEmpty() && url.startsWith("https://")) {
            AppUpdateInfo(
                versionCode = code,
                versionName = name,
                downloadUrl = url,
                changelog = changelog.ifEmpty { "Bug fixes and improvements." }
            )
        } else {
            null
        }
    }

    fun saveAvailableUpdate(info: AppUpdateInfo) {
        prefs.edit()
            .putInt(KEY_UPDATE_VERSION_CODE, info.versionCode)
            .putString(KEY_UPDATE_VERSION_NAME, info.versionName)
            .putString(KEY_UPDATE_DOWNLOAD_URL, info.downloadUrl)
            .putString(KEY_UPDATE_CHANGELOG, info.changelog)
            .commit()
        refreshSnapshot()
    }

    fun clearAvailableUpdate() {
        prefs.edit()
            .remove(KEY_UPDATE_VERSION_CODE)
            .remove(KEY_UPDATE_VERSION_NAME)
            .remove(KEY_UPDATE_DOWNLOAD_URL)
            .remove(KEY_UPDATE_CHANGELOG)
            .commit()
        refreshSnapshot()
    }

    fun getNotifiedUpdateVersionCode(): Int = prefs.getInt(KEY_UPDATE_NOTIFIED_CODE, 0)

    fun setNotifiedUpdateVersionCode(versionCode: Int) {
        prefs.edit().putInt(KEY_UPDATE_NOTIFIED_CODE, versionCode).commit()
        refreshSnapshot()
    }

    fun getDismissedUpdateVersionCode(): Int = prefs.getInt(KEY_UPDATE_DISMISSED_CODE, 0)

    fun setDismissedUpdateVersionCode(versionCode: Int) {
        prefs.edit().putInt(KEY_UPDATE_DISMISSED_CODE, versionCode).commit()
        refreshSnapshot()
    }

    fun getLastUpdateCheckMs(): Long = prefs.getLong(KEY_UPDATE_LAST_CHECK_MS, 0L)

    fun setLastUpdateCheckMs(timestampMs: Long) {
        prefs.edit().putLong(KEY_UPDATE_LAST_CHECK_MS, timestampMs).commit()
        refreshSnapshot()
    }

    fun refreshSnapshot() {
        cachedActiveLanguage = null
        cachedActiveTone = null
        _settingsFlow.value = readSnapshot()
    }

    private fun readSnapshot(): AppSettingsSnapshot {
        val defaultLang = getDefaultOutputLanguage()
        val defaultTone = getDefaultTone()
        return AppSettingsSnapshot(
            apiKeyConfigured = secureKeyStore.hasApiKey(),
            selectedModel = getSelectedModel(),
            defaultOutputLanguage = defaultLang,
            defaultTone = defaultTone,
            activeLanguage = getActiveLanguage(),
            activeTone = getActiveTone(),
            recentCustomLanguages = getRecentCustomLanguages(),
            autoRetryEnabled = isAutoRetryEnabled(),
            autoCopyToClipboard = isAutoCopyToClipboardEnabled(),
            defaultWhisperBoost = isDefaultWhisperBoostEnabled(),
            activeWhisperBoost = isActiveWhisperBoostEnabled(),
            defaultKeyboardView = getDefaultKeyboardView(),
            autoCorrectEnabled = isAutoCorrectEnabled(),
            activeFontStyle = getActiveFontStyle(),
            screenTranslateBubbleEnabled = isScreenTranslateBubbleEnabled(),
            notificationTranslateEnabled = isNotificationTranslateEnabled(),
            readingLanguage = getReadingLanguage(),
            availableUpdate = getAvailableUpdate(),
            notifiedUpdateVersionCode = getNotifiedUpdateVersionCode(),
            dismissedUpdateVersionCode = getDismissedUpdateVersionCode(),
            lastUpdateCheckMs = getLastUpdateCheckMs()
        )
    }

    companion object {
        private const val PREFS_NAME = "voiceflow_settings_prefs"
        private const val KEY_MODEL = "selected_model"
        private const val KEY_DEFAULT_LANGUAGE = "default_output_language"
        private const val KEY_DEFAULT_TONE = "default_tone"
        private const val KEY_ACTIVE_LANGUAGE = "active_language"
        private const val KEY_ACTIVE_TONE = "active_tone"
        private const val KEY_RECENT_CUSTOM_LANGUAGES = "recent_custom_languages"
        private const val KEY_AUTO_RETRY = "auto_retry_enabled"
        private const val KEY_AUTO_COPY = "auto_copy_to_clipboard"
        private const val KEY_DEFAULT_WHISPER_BOOST = "default_whisper_boost"
        private const val KEY_ACTIVE_WHISPER_BOOST = "active_whisper_boost"
        private const val KEY_DEFAULT_KEYBOARD_VIEW = "default_keyboard_view"
        private const val KEY_AUTO_CORRECT = "auto_correct_enabled"
        private const val KEY_ACTIVE_FONT_STYLE = "active_font_style"
        private const val KEY_SCREEN_TRANSLATE_BUBBLE = "screen_translate_bubble_enabled"
        private const val KEY_NOTIFICATION_TRANSLATE = "notification_translate_enabled"
        private const val KEY_READING_LANGUAGE = "reading_language"
        private const val KEY_UPDATE_VERSION_CODE = "update_version_code"
        private const val KEY_UPDATE_VERSION_NAME = "update_version_name"
        private const val KEY_UPDATE_DOWNLOAD_URL = "update_download_url"
        private const val KEY_UPDATE_CHANGELOG = "update_changelog"
        private const val KEY_UPDATE_NOTIFIED_CODE = "update_notified_version_code"
        private const val KEY_UPDATE_DISMISSED_CODE = "update_dismissed_version_code"
        private const val KEY_UPDATE_LAST_CHECK_MS = "update_last_check_ms"
        private const val MAX_CUSTOM_LANGUAGES = 8

        @Volatile
        private var INSTANCE: AppPreferences? = null

        fun getInstance(context: Context): AppPreferences {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: AppPreferences(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
