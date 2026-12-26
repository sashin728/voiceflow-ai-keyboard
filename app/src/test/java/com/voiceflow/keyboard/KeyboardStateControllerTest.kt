package com.voiceflow.keyboard

import com.voiceflow.keyboard.ime.KeyPage
import com.voiceflow.keyboard.ime.KeyboardMode
import com.voiceflow.keyboard.ime.KeyboardStateController
import com.voiceflow.keyboard.ime.ShiftState
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardStateControllerTest {

    @Test
    fun defaultsToVoiceModeAndLowercaseNoAutoCap() {
        val controller = KeyboardStateController()
        assertEquals(KeyboardMode.VOICE, controller.mode)
        assertEquals(ShiftState.LOWERCASE, controller.shiftState)
        assertEquals(KeyPage.LETTERS, controller.keyPage)
        assertEquals("h", controller.resolveAndConsumeKeyText("h"))
    }

    @Test
    fun verbatimHinglishTypingNeverAltersSpellingOrCapitalizesAfterPunctuation() {
        val controller = KeyboardStateController()
        controller.switchToTyping()

        val typed = listOf("m", "a", "i", " ", "k", "a", "l", ".", " ", "a", "a", "u", "n", "g", "a")
            .joinToString("") { controller.resolveAndConsumeKeyText(it) }

        assertEquals("mai kal. aaunga", typed)
        assertEquals(ShiftState.LOWERCASE, controller.shiftState)
    }

    @Test
    fun singleShiftTapCapitalizesOnlyNextLetter() {
        val controller = KeyboardStateController()
        controller.switchToTyping()

        assertEquals(ShiftState.SHIFT_ONCE, controller.onShiftTap(1000L))
        assertEquals("A", controller.resolveAndConsumeKeyText("a"))
        assertEquals(ShiftState.LOWERCASE, controller.shiftState)
        assertEquals("b", controller.resolveAndConsumeKeyText("b"))
    }

    @Test
    fun doubleShiftTapLocksCapsUntilTappedAgain() {
        val controller = KeyboardStateController(doubleTapThresholdMs = 400L)
        controller.switchToTyping()

        assertEquals(ShiftState.SHIFT_ONCE, controller.onShiftTap(1000L))
        assertEquals(ShiftState.CAPS_LOCK, controller.onShiftTap(1250L))

        assertEquals("H", controller.resolveAndConsumeKeyText("h"))
        assertEquals("I", controller.resolveAndConsumeKeyText("i"))
        assertEquals("!", controller.resolveAndConsumeKeyText("!"))
        assertEquals(ShiftState.CAPS_LOCK, controller.shiftState)

        assertEquals(ShiftState.LOWERCASE, controller.onShiftTap(2000L))
        assertEquals("a", controller.resolveAndConsumeKeyText("a"))
    }

    @Test
    fun symbolsPagesCycleAndCommitExactCurrencyAndEmoji() {
        val controller = KeyboardStateController()
        controller.switchToTyping()

        controller.setPage(KeyPage.SYMBOLS_1)
        assertEquals("₹", controller.resolveAndConsumeKeyText("₹"))
        controller.onShiftTap(1000L)
        assertEquals(KeyPage.SYMBOLS_2, controller.keyPage)
        assertEquals("$", controller.resolveAndConsumeKeyText("$"))
        assertEquals("🙏", controller.resolveAndConsumeKeyText("🙏"))
        controller.onShiftTap(1200L)
        assertEquals(KeyPage.SYMBOLS_1, controller.keyPage)
    }

    @Test
    fun topRowContainsGboardDigitHintsAndNumpadPageWorks() {
        assertEquals("1", KeyboardStateController.TOP_ROW_DIGIT_HINTS["q"])
        assertEquals("5", KeyboardStateController.TOP_ROW_DIGIT_HINTS["t"])
        assertEquals("0", KeyboardStateController.TOP_ROW_DIGIT_HINTS["p"])
        assertEquals(10, KeyboardStateController.TOP_ROW_DIGIT_HINTS.size)

        val controller = KeyboardStateController()
        controller.switchToTyping()
        controller.setPage(KeyPage.NUMPAD)
        assertEquals(KeyPage.NUMPAD, controller.keyPage)
        assertEquals("7", controller.resolveAndConsumeKeyText("7"))
    }

    @Test
    fun autoCapTriggersOnlyWhenExplicitlyCalledForAutoOn() {
        val controller = KeyboardStateController()
        controller.switchToTyping()
        assertEquals(ShiftState.LOWERCASE, controller.shiftState)

        controller.applyAutoCapIfLowercase()
        assertEquals(ShiftState.SHIFT_ONCE, controller.shiftState)
        assertEquals("H", controller.resolveAndConsumeKeyText("h"))
        assertEquals(ShiftState.LOWERCASE, controller.shiftState)
    }
}
