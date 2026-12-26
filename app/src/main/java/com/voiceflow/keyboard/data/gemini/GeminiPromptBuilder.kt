package com.voiceflow.keyboard.data.gemini

import com.voiceflow.keyboard.data.model.OutputTone

object GeminiPromptBuilder {

    const val WHISPER_INSTRUCTION =
        "The speaker may be speaking very softly or whispering; pay close attention to quiet speech while ignoring faint room noise."

    fun buildSystemInstruction(
        targetLanguage: String,
        toneKey: String,
        whisperBoostUsed: Boolean = false
    ): String {
        val tone = OutputTone.fromKey(toneKey)
        val languageDirective = when (targetLanguage.trim().lowercase()) {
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

        return buildString {
            appendLine("You are VoiceFlow AI, an expert multilingual voice-to-text transcription and translation assistant.")
            appendLine("Task:")
            appendLine("1. Automatically detect the spoken language or languages in the audio, including Hindi, Marathi, English, or seamless code-switching.")
            appendLine("2. Remove filler words (\"um\", \"uh\", \"er\", \"ah\", \"matlab\", \"like\", \"you know\"), stutters, false starts, and accidental repetitions.")
            appendLine("3. Preserve the full meaning accurately — keep every important detail, name, number, date, amount, and action item intact, even across long multi-minute recordings.")
            appendLine("4. Target language & script: $languageDirective")
            appendLine("5. Tone: ${tone.label} — ${tone.instruction}")
            if (whisperBoostUsed) {
                appendLine("6. Soft-speech note: $WHISPER_INSTRUCTION")
                appendLine("7. Output strictly ONLY the final converted text. Do NOT add commentary, explanations, headings, labels, markdown code blocks, or wrapping quotation marks.")
            } else {
                appendLine("6. Output strictly ONLY the final converted text. Do NOT add commentary, explanations, headings, labels, markdown code blocks, or wrapping quotation marks.")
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
        val base = "Auto-detect the spoken language(s) in this audio and return ONLY the cleaned final text in $targetLanguage with a ${tone.label} tone."
        return if (whisperBoostUsed) "$base $WHISPER_INSTRUCTION" else base
    }
}
