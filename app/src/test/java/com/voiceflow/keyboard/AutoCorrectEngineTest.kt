package com.voiceflow.keyboard

import com.voiceflow.keyboard.ime.AutoCorrectEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCorrectEngineTest {

    @Test
    fun fixesCommonEnglishTyposAndPreservesCasing() {
        val lower = AutoCorrectEngine.findCorrection("hello teh")
        assertNotNull(lower)
        assertEquals("teh", lower?.originalWord)
        assertEquals("the", lower?.correctedWord)

        val capitalized = AutoCorrectEngine.findCorrection("Teh")
        assertEquals("The", capitalized?.correctedWord)

        val upper = AutoCorrectEngine.findCorrection("TEH")
        assertEquals("THE", upper?.correctedWord)

        val contraction = AutoCorrectEngine.findCorrection("i dont")
        assertEquals("don't", contraction?.correctedWord)
    }

    @Test
    fun leavesHinglishAndMarathiWordsUntouched() {
        val hinglishWords = listOf(
            "mai", "mera", "meri", "hai", "nahi", "kya", "kal", "aaj", "subah",
            "hum", "tum", "aur", "matlab", "kar", "raha", "hoon", "main", "par", "ill"
        )
        for (word in hinglishWords) {
            assertNull("Must not auto-correct Hinglish/valid word '$word'", AutoCorrectEngine.findCorrection(word))
        }
    }

    @Test
    fun ignoresWordsInsideUrlsOrEmailsOrAfterDigits() {
        assertNull(AutoCorrectEngine.findCorrection("user@teh"))
        assertNull(AutoCorrectEngine.findCorrection("example.com/teh"))
        assertNull(AutoCorrectEngine.findCorrection("123teh"))
    }

    @Test
    fun sentenceAutoCapitalizeTriggersOnlyAtSentenceStart() {
        assertTrue(AutoCorrectEngine.shouldAutoCapitalize(""))
        assertTrue(AutoCorrectEngine.shouldAutoCapitalize(null))
        assertTrue(AutoCorrectEngine.shouldAutoCapitalize("   "))
        assertTrue(AutoCorrectEngine.shouldAutoCapitalize("Hello.\n"))
        assertTrue(AutoCorrectEngine.shouldAutoCapitalize("Hello. "))
        assertTrue(AutoCorrectEngine.shouldAutoCapitalize("Ready? "))
        assertTrue(AutoCorrectEngine.shouldAutoCapitalize("Done!  "))

        assertFalse(AutoCorrectEngine.shouldAutoCapitalize("Hello."))
        assertFalse(AutoCorrectEngine.shouldAutoCapitalize("Hello world"))
        assertFalse(AutoCorrectEngine.shouldAutoCapitalize("Hello world "))
        assertFalse(AutoCorrectEngine.shouldAutoCapitalize("file.t"))
    }
}
