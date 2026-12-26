package com.voiceflow.keyboard.data.model

data class LanguageOption(
    val id: String,
    val label: String,
    val chipLabel: String = label,
    val subtitle: String = ""
)

enum class OutputTone(
    val key: String,
    val label: String,
    val instruction: String
) {
    CLEAN(
        key = "Clean",
        label = "Clean",
        instruction = "Clear, polished, natural sentences with accurate punctuation and zero filler words."
    ),
    CASUAL(
        key = "Casual",
        label = "Casual",
        instruction = "Friendly, relaxed, conversational chat/WhatsApp style while keeping the full meaning clear."
    ),
    FORMAL(
        key = "Formal",
        label = "Formal",
        instruction = "Professional, polite, structured tone suitable for emails, clients, and workplace messages."
    ),
    BULLET_POINTS(
        key = "Bullet Points",
        label = "Bullet Points",
        instruction = "Organize the spoken points into concise bullet points starting with '- '. Preserve all facts, numbers, and action items."
    );

    companion object {
        fun fromKey(key: String?): OutputTone =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: CLEAN
    }
}

object OutputModes {
    const val DEFAULT_LANGUAGE = "Hinglish"
    const val DEFAULT_TONE = "Clean"
    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

    val MODEL_PRESETS: List<String> = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.8-flash"
    )

    val PRIMARY_CHIPS: List<LanguageOption> = listOf(
        LanguageOption("Hinglish", "Hinglish", "Hinglish", "Roman script, conversational"),
        LanguageOption("English", "English", "English", "Clean standard English"),
        LanguageOption("Casual Eng", "Casual Eng", "Casual Eng", "WhatsApp / chat English"),
        LanguageOption("Marathi", "Marathi", "Marathi", "मराठी (Devanagari script)"),
        LanguageOption("Hindi", "Hindi", "Hindi", "हिन्दी (Devanagari script)")
    )

    val MORE_LANGUAGES: List<LanguageOption> = listOf(
        LanguageOption("Gujarati", "Gujarati", "Gujarati", "ગુજરાતી"),
        LanguageOption("Tamil", "Tamil", "Tamil", "தமிழ்"),
        LanguageOption("Punjabi", "Punjabi", "Punjabi", "ਪੰਜਾਬੀ"),
        LanguageOption("Bengali", "Bengali", "Bengali", "বাংলা"),
        LanguageOption("Telugu", "Telugu", "Telugu", "తెలుగు"),
        LanguageOption("Kannada", "Kannada", "Kannada", "ಕನ್ನಡ"),
        LanguageOption("Urdu", "Urdu", "Urdu", "اردو"),
        LanguageOption("Malayalam", "Malayalam", "Malayalam", "മലയാളം"),
        LanguageOption("Odia", "Odia", "Odia", "ଓଡ଼ିଆ"),
        LanguageOption("Spanish", "Spanish", "Spanish", "Español"),
        LanguageOption("French", "French", "French", "Français"),
        LanguageOption("Arabic", "Arabic", "Arabic", "العربية"),
        LanguageOption("German", "German", "German", "Deutsch"),
        LanguageOption("Portuguese", "Portuguese", "Portuguese", "Português"),
        LanguageOption("Japanese", "Japanese", "Japanese", "日本語"),
        LanguageOption("Korean", "Korean", "Korean", "한국어")
    )

    val ALL_PRESETS: List<LanguageOption> = PRIMARY_CHIPS + MORE_LANGUAGES

    fun isPrimaryChip(language: String): Boolean =
        PRIMARY_CHIPS.any { it.id.equals(language, ignoreCase = true) }

    fun displayChipLabel(language: String): String =
        ALL_PRESETS.firstOrNull { it.id.equals(language, ignoreCase = true) }?.chipLabel ?: language
}
