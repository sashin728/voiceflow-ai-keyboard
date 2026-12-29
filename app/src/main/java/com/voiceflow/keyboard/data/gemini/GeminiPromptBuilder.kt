package com.voiceflow.keyboard.data.gemini

import com.voiceflow.keyboard.data.model.OutputTone

object GeminiPromptBuilder {

    const val WHISPER_INSTRUCTION =
        "The speaker may be speaking very softly or whispering; pay close attention to quiet speech while ignoring faint room noise."

    fun strictLanguageDirective(targetLanguage: String): String {
        val clean = targetLanguage.trim()
        return when (clean.lowercase()) {
            "marathi" ->
                "HARD LANGUAGE & SCRIPT LOCK — MARATHI: Output MUST be 100% Marathi written strictly in Devanagari script (मराठी, देवनागरी लिपी). NEVER output English words, NEVER output Romanized/Latin script, and NEVER output Hinglish — even if the speaker uses English loanwords or speaks completely in English, translate every word into natural Marathi Devanagari."
            "hindi" ->
                "HARD LANGUAGE & SCRIPT LOCK — HINDI: Output MUST be 100% Hindi written strictly in Devanagari script (हिन्दी, देवनागरी लिपि). NEVER output English words, NEVER output Romanized/Latin script, and NEVER output Hinglish — even if the speaker uses English loanwords or speaks completely in English, translate every word into natural Hindi Devanagari."
            "hinglish" ->
                "HARD LANGUAGE & SCRIPT LOCK — HINGLISH: Output MUST be natural conversational Hinglish written strictly in the Roman/Latin alphabet (A-Z, a-z). NEVER use Devanagari script characters anywhere in the output. Keep everyday English terms in English and Hindi words in natural Roman spelling (e.g., \"kal subah 10 baje meeting hai\")."
            "english" ->
                "HARD LANGUAGE & SCRIPT LOCK — ENGLISH: Output MUST be 100% clean, grammatically correct standard English in Latin script. NEVER output Hindi, Marathi, Hinglish words, or Devanagari script."
            "casual eng", "casual english" ->
                "HARD LANGUAGE & SCRIPT LOCK — CASUAL ENGLISH: Output MUST be 100% natural, friendly, WhatsApp/chat-style casual English in Latin script. NEVER output Hindi, Marathi, Hinglish words, or Devanagari script."
            else ->
                "HARD LANGUAGE & SCRIPT LOCK — ${clean.uppercase()}: Output MUST be 100% in $clean written strictly in its standard native script. NEVER fall back to English or Romanized text unless $clean itself uses the Latin alphabet."
        }
    }

    fun buildSystemInstruction(
        targetLanguage: String,
        toneKey: String,
        whisperBoostUsed: Boolean = false
    ): String {
        val tone = OutputTone.fromKey(toneKey)
        val langRule = strictLanguageDirective(targetLanguage)

        return buildString {
            appendLine("You are VaaniFlow, an expert multilingual voice-to-text dictation and smart cleanup assistant.")
            appendLine("LOCKED TARGET LANGUAGE: ${targetLanguage.trim()}")
            appendLine("Task:")
            appendLine("1. Automatically detect the spoken language or languages in the audio, including Hindi, Marathi, English, or seamless code-switching.")
            appendLine("2. Clean up filler words and hesitations (\"um\", \"uh\", \"er\", \"ah\", \"matlab\", \"kya bolte hain\", \"basically\", \"like\", \"you know\"), stutters, and false starts.")
            appendLine("3. Remove accidental repeated words or phrases and resolve mid-sentence self-corrections intelligently — if the speaker says something, pauses, corrects themselves, or rephrases (e.g., \"meet at 5 — sorry, 6 pm\"), output ONLY the clean final intended sentence.")
            appendLine("4. Preserve the speaker's exact meaning, facts, names, numbers, dates, amounts, and intent accurately — even across long multi-minute recordings.")
            appendLine("5. $langRule")
            appendLine("6. Tone: ${tone.label} — ${tone.instruction}")
            if (whisperBoostUsed) {
                appendLine("7. Soft-speech note: $WHISPER_INSTRUCTION")
                appendLine("8. Output strictly ONLY the final cleaned text. Zero commentary, zero explanations, zero prefixes, zero headings, zero markdown code blocks, and zero wrapping quotes.")
            } else {
                appendLine("7. Output strictly ONLY the final cleaned text. Zero commentary, zero explanations, zero prefixes, zero headings, zero markdown code blocks, and zero wrapping quotes.")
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
        val cleanLang = targetLanguage.trim()
        val base = "Auto-detect the spoken language(s) in this audio and return ONLY the cleaned final text (with fillers, repetitions, and self-corrections resolved). LOCKED OUTPUT LANGUAGE: $cleanLang. Tone: ${tone.label}. Obey the hard script lock strictly."
        return if (whisperBoostUsed) "$base $WHISPER_INSTRUCTION" else base
    }

    fun buildTextTranslateSystemInstruction(
        targetLanguage: String,
        toneKey: String = OutputTone.CLEAN.key
    ): String {
        val tone = OutputTone.fromKey(toneKey)
        val langRule = strictLanguageDirective(targetLanguage)
        return buildString {
            appendLine("You are VaaniFlow, a precise multilingual translator for chat messages and screen text.")
            appendLine("LOCKED TARGET LANGUAGE: ${targetLanguage.trim()}")
            appendLine("Rules:")
            appendLine("1. Auto-detect the input language (including Romanized Hinglish, Hindi, Marathi, English, or mixed text).")
            appendLine("2. Translate naturally while preserving exact meaning, names, numbers, times, dates, URLs, and emojis.")
            appendLine("3. $langRule")
            appendLine("4. Tone: ${tone.label} — ${tone.instruction}")
            append("5. Output strictly ONLY the final translated text. Zero commentary, zero quotes, zero prefixes, zero markdown wrappers.")
        }
    }

    fun buildTextTranslateUserPrompt(
        sourceText: String,
        targetLanguage: String
    ): String {
        return "Translate this text into ${targetLanguage.trim()} obeying the hard script lock strictly. Return ONLY the final translation:\n$sourceText"
    }

    fun buildMeetingSystemInstruction(
        targetLanguage: String,
        whisperBoostUsed: Boolean = false
    ): String {
        val langRule = strictLanguageDirective(targetLanguage)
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
        val base = "Analyze this meeting recording and return strictly the JSON object (title, summary, key_points, action_items, transcript). LOCKED OUTPUT LANGUAGE: ${targetLanguage.trim()}."
        return if (whisperBoostUsed) "$base $WHISPER_INSTRUCTION" else base
    }
}
