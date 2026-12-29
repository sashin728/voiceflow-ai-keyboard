package com.voiceflow.keyboard

import com.voiceflow.keyboard.ime.TypeTranslateController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TypeTranslateControllerTest {

    @Test
    fun disabledByDefaultAndIgnoresEditingOperations() {
        val controller = TypeTranslateController()
        assertFalse(controller.isEnabled)
        assertFalse(controller.isTranslating)
        assertEquals("", controller.bufferText)

        controller.append("hello")
        assertEquals("", controller.bufferText)
        assertFalse(controller.backspace())
        controller.replaceTrailingWord(3, "world ")
        assertEquals("", controller.bufferText)
        assertNull(controller.beginTranslation())
    }

    @Test
    fun buffersTextHandlesUnicodeBackspaceAndReplacesTrailingWord() {
        val controller = TypeTranslateController()
        assertTrue(controller.toggle())
        assertTrue(controller.isEnabled)

        controller.append("kal subah teh 🙏")
        assertEquals("kal subah teh 🙏", controller.bufferText)

        // Backspace removes the full surrogate-pair emoji cleanly.
        assertTrue(controller.backspace())
        assertEquals("kal subah teh ", controller.bufferText)

        // Remove trailing space and replace "teh" with "the ".
        assertTrue(controller.backspace())
        controller.replaceTrailingWord(originalLength = 3, replacementWithDelimiter = "the ")
        assertEquals("kal subah the ", controller.bufferText)

        controller.clear()
        assertEquals("", controller.bufferText)
        assertFalse(controller.backspace())
    }

    @Test
    fun beginTranslationTrimsPreventsDoubleSubmitAndHandlesSuccessAndFailure() {
        val controller = TypeTranslateController()
        controller.setEnabled(true)

        // Whitespace-only input cannot be submitted.
        controller.append("   ")
        assertNull(controller.beginTranslation())
        assertFalse(controller.isTranslating)

        controller.clear()
        controller.append("  aap abhi kahan ho  ")
        assertEquals("aap abhi kahan ho", controller.beginTranslation())
        assertTrue(controller.isTranslating)

        // Reject duplicate submission while in flight.
        assertNull(controller.beginTranslation())

        // On failure, buffer is preserved so the user can retry without losing text.
        controller.completeTranslationFailure()
        assertFalse(controller.isTranslating)
        assertEquals("  aap abhi kahan ho  ", controller.bufferText)

        // Retry succeeds -> clears buffer and resets translating flag.
        assertEquals("aap abhi kahan ho", controller.beginTranslation())
        controller.completeTranslationSuccess()
        assertFalse(controller.isTranslating)
        assertEquals("", controller.bufferText)
    }

    @Test
    fun disablingClearsInFlightTranslatingFlag() {
        val controller = TypeTranslateController()
        controller.setEnabled(true)
        controller.append("hello")
        assertEquals("hello", controller.beginTranslation())
        assertTrue(controller.isTranslating)

        controller.setEnabled(false)
        assertFalse(controller.isEnabled)
        assertFalse(controller.isTranslating)
    }
}
