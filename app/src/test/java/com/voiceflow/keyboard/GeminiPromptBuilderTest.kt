package com.voiceflow.keyboard

import com.voiceflow.keyboard.data.gemini.GeminiPromptBuilder
import com.voiceflow.keyboard.util.FormatUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiPromptBuilderTest {

    @Test
    fun hinglishPromptEnforcesRomanScriptAndFillerRemoval() {
        val prompt = GeminiPromptBuilder.buildSystemInstruction("Hinglish", "Clean")
        assertTrue(prompt.contains("Roman/Latin alphabet"))
        assertTrue(prompt.contains("NEVER use Devanagari"))
        assertTrue(prompt.contains("matlab"))
        assertTrue(prompt.contains("ONLY the final cleaned text"))
    }

    @Test
    fun bulletPointsToneAddsBulletFormattingInstruction() {
        val prompt = GeminiPromptBuilder.buildSystemInstruction("English", "Bullet Points")
        assertTrue(prompt.contains("bullet points"))
        assertTrue(prompt.contains("'- '"))
    }

    @Test
    fun marathiAndHindiEnforceDevanagari() {
        val marathi = GeminiPromptBuilder.buildSystemInstruction("Marathi", "Formal")
        val hindi = GeminiPromptBuilder.buildSystemInstruction("Hindi", "Casual")
        assertTrue(marathi.contains("100% Marathi written strictly in Devanagari script"))
        assertTrue(marathi.contains("NEVER output English words"))
        assertTrue(marathi.contains("NEVER output Romanized/Latin script"))
        assertTrue(hindi.contains("100% Hindi written strictly in Devanagari script"))
        assertTrue(hindi.contains("NEVER output English words"))
        assertTrue(hindi.contains("NEVER output Romanized/Latin script"))
    }

    @Test
    fun englishAndCustomLanguagesApplyStrictScriptLock() {
        val english = GeminiPromptBuilder.strictLanguageDirective("English")
        assertTrue(english.contains("100% clean, grammatically correct standard English"))
        assertTrue(english.contains("NEVER output Hindi, Marathi, Hinglish words, or Devanagari script"))

        val casual = GeminiPromptBuilder.strictLanguageDirective("Casual Eng")
        assertTrue(casual.contains("100% natural, friendly, WhatsApp/chat-style casual English"))
        assertTrue(casual.contains("NEVER output Hindi, Marathi, Hinglish words, or Devanagari script"))

        val custom = GeminiPromptBuilder.strictLanguageDirective("Gujarati")
        assertTrue(custom.contains("HARD LANGUAGE & SCRIPT LOCK — GUJARATI"))
        assertTrue(custom.contains("standard native script"))
        assertTrue(custom.contains("NEVER fall back to English or Romanized text"))
    }

    @Test
    fun textTranslatePromptsIncludeLockedLanguageAndSourceText() {
        val sys = GeminiPromptBuilder.buildTextTranslateSystemInstruction("Marathi", "Clean")
        assertTrue(sys.contains("LOCKED TARGET LANGUAGE: Marathi"))
        assertTrue(sys.contains("100% Marathi written strictly in Devanagari script"))
        assertTrue(sys.contains("ONLY the final translated text"))

        val user = GeminiPromptBuilder.buildTextTranslateUserPrompt("aap abhi kahan ho", "Marathi")
        assertTrue(user.contains("Marathi"))
        assertTrue(user.contains("aap abhi kahan ho"))
        assertTrue(user.contains("hard script lock"))
    }

    @Test
    fun formatDurationHandlesMinutesAndOverOneHour() {
        assertEquals("00:00", FormatUtils.formatDuration(0L))
        assertEquals("04:09", FormatUtils.formatDuration(249_000L))
        assertEquals("1:05:03", FormatUtils.formatDuration((3600 + 300 + 3) * 1000L))
    }

    @Test
    fun formatFileSizeFormatsCorrectly() {
        assertEquals("512 B", FormatUtils.formatFileSize(512L))
        assertEquals("1.0 KB", FormatUtils.formatFileSize(1024L))
        assertEquals("5.00 MB", FormatUtils.formatFileSize(5L * 1024L * 1024L))
    }

    @Test
    fun whisperInstructionAddedOnlyWhenWhisperBoostEnabled() {
        val normalSys = GeminiPromptBuilder.buildSystemInstruction("Hinglish", "Clean", whisperBoostUsed = false)
        val whisperSys = GeminiPromptBuilder.buildSystemInstruction("Hinglish", "Clean", whisperBoostUsed = true)
        val normalUser = GeminiPromptBuilder.buildUserPrompt("Hinglish", "Clean", whisperBoostUsed = false)
        val whisperUser = GeminiPromptBuilder.buildUserPrompt("Hinglish", "Clean", whisperBoostUsed = true)

        assertTrue(!normalSys.contains(GeminiPromptBuilder.WHISPER_INSTRUCTION))
        assertTrue(whisperSys.contains(GeminiPromptBuilder.WHISPER_INSTRUCTION))
        assertTrue(!normalUser.contains(GeminiPromptBuilder.WHISPER_INSTRUCTION))
        assertTrue(whisperUser.contains(GeminiPromptBuilder.WHISPER_INSTRUCTION))
    }

    @Test
    fun dictationPromptIncludesWisprStyleSelfCorrectionCleanup() {
        val prompt = GeminiPromptBuilder.buildSystemInstruction("Hinglish", "Clean")
        assertTrue(prompt.contains("VaaniFlow"))
        assertTrue(prompt.contains("kya bolte hain"))
        assertTrue(prompt.contains("basically"))
        assertTrue(prompt.contains("self-corrections"))
        assertTrue(prompt.contains("clean final intended sentence"))
    }

    @Test
    fun meetingPromptRequestsStructuredJsonFields() {
        val sys = GeminiPromptBuilder.buildMeetingSystemInstruction("Hinglish", whisperBoostUsed = true)
        assertTrue(sys.contains("\"summary\""))
        assertTrue(sys.contains("\"key_points\""))
        assertTrue(sys.contains("\"action_items\""))
        assertTrue(sys.contains("\"transcript\""))
        assertTrue(sys.contains(GeminiPromptBuilder.WHISPER_INSTRUCTION))
    }
}
