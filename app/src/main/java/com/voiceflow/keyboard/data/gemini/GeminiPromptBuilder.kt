package com.voiceflow.keyboard.data.gemini

import com.voiceflow.keyboard.data.model.OutputTone

object GeminiPromptBuilder {

    const val WHISPER_INSTRUCTION =
        "The speaker may be speaking very softly or whispering; pay close attention to quiet speech while ignoring faint room noise."

    private fun languageDirective(targetLanguage: String): String {
        return when (targetLanguage.trim().lowercase()) {
            "hinglish" ->
                "Write natural, conversational Hinglish strictly in the Roman (Latin) alphabet — NEVER use Devanagari script. Keep common English terms in English and Hindi words in familiar everyday Roman spelling (e.g., \"kal subah meeting 10 baje reschedule kar denge\")."
            "english" ->
                "Write clean, natural, grammatically correct standard English."
            "casual eng", "casual english" ->
                "Write natural, friendly, WhatsApp/chat-style casual English with smooth everyday phrasing."
            "marathi" ->
                "Write natural, fluent Marathi strictly in Devanagari script."
            "hindi" ->
                "Write clean, natural Hindi strictly in Devanagari script."
            else ->
                "Write natural, fluent ${targetLanguage.trim()} in its standard native script."
        }
    }

    fun buildSystemInstruction(
        targetLanguage: String,
        toneKey: String,
        whisperBoostUsed: Boolean = false
    ): String {
        val tone = OutputTone.fromKey(toneKey)
        val langRule = languageDirective(targetLanguage)

        return buildString {
            appendLine("You are VaaniFlow, an expert multilingual voice-to-text dictation and smart cleanup assistant.")
            appendLine("Task:")
            appendLine("1. Automatically detect the spoken language or languages in the audio, including Hindi, Marathi, English, or seamless code-switching.")
            appendLine("2. Clean up filler words and hesitations (\"um\", \"uh\", \"er\", \"ah\", \"matlab\", \"kya bolte hain\", \"basically\", \"like\", \"you know\"), stutters, and false starts.")
            appendLine("3. Remove accidental repeated words or phrases and resolve mid-sentence self-corrections intelligently — if the speaker says something, pauses, corrects themselves, or rephrases (e.g., \"meet at 5 — sorry, 6 pm\"), output ONLY the clean final intended sentence.")
            appendLine("4. Preserve the speaker's exact meaning, facts, names, numbers, dates, amounts, and intent accurately — even across long multi-minute recordings.")
            appendLine("5. Target language & script: $langRule")
            appendLine("6. Tone: ${tone.label} — ${tone.instruction}")
            if (whisperBoostUsed) {
                appendLine("7. Soft-speech note: $WHISPER_INSTRUCTION")
                appendLine("8. Output strictly ONLY the final cleaned text. Do NOT add commentary, explanations, headings, labels, markdown code blocks, or wrapping quotation marks.")
            } else {
                appendLine("7. Output strictly ONLY the final cleaned text. Do NOT add commentary, explanations, headings, labels, markdown code blocks, or wrapping quotation marks.")
            }
            append("If the audio contains no intelligible speech, return an empty response.")
        }
    }

    fun buildUserPrompt(
        targetLanguage: String,
        toneKey: String,
        whisperBoostUsed: Boolean = false
    ): String {
        val tone = OutputTone.fromKey(toneKey)
        val base = "Auto-detect the spoken language(s) in this audio and return ONLY the cleaned final text (with fillers, repetitions, and self-corrections resolved) in $targetLanguage with a ${tone.label} tone."
        return if (whisperBoostUsed) "$base $WHISPER_INSTRUCTION" else base
    }

    fun buildMeetingSystemInstruction(
        targetLanguage: String,
        whisperBoostUsed: Boolean = false
    ): String {
        val langRule = languageDirective(targetLanguage)
        return buildString {
            appendLine("You are VaaniFlow, an expert multilingual meeting notes and summarization assistant.")
            appendLine("1. Auto-detect all spoken languages (including Hindi, Marathi, English, or code-switching) across the full recording.")
            appendLine("2. Ignore filler words (\"um\", \"uh\", \"matlab\", \"kya bolte hain\", \"basically\"), stutters, false starts, and accidental repetitions.")
            appendLine("3. Language & script for ALL output fields: $langRule")
            if (whisperBoostUsed) {
                appendLine("4. Soft-speech note: $WHISPER_INSTRUCTION")
            }
            appendLine("Return ONLY a valid JSON object matching this exact schema (no markdown fences, no commentary outside JSON):")
            appendLine("{")
            appendLine("  \"title\": \"Short descriptive meeting title (4-7 words)\",")
            appendLine("  \"summary\": \"Concise 2-4 sentence overview of what was discussed and decided\",")
            appendLine("  \"key_points\": [\"Key point 1\", \"Key point 2\"],")
            appendLine("  \"action_items\": [\"Specific next step or owner task 1\", \"Action item 2\"],")
            appendLine("  \"transcript\": \"Full clean, readable transcript with filler words and self-corrections removed\"")
            append("}")
        }
    }

    fun buildMeetingUserPrompt(
        targetLanguage: String,
        whisperBoostUsed: Boolean = false
    ): String {
        val base = "Analyze this meeting recording and return strictly the JSON object (title, summary, key_points, action_items, transcript) in $targetLanguage."
        return if (whisperBoostUsed) "$base $WHISPER_INSTRUCTION" else base
    }
}
