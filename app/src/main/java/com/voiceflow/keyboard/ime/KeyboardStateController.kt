package com.voiceflow.keyboard.ime

enum class KeyboardMode {
    VOICE,
    TYPING
}

enum class ShiftState {
    LOWERCASE,
    SHIFT_ONCE,
    CAPS_LOCK
}

enum class KeyPage {
    LETTERS,
    SYMBOLS_1,
    SYMBOLS_2,
    NUMPAD
}

/**
 * Pure Kotlin state machine for the built-in QWERTY, Symbols, and Calculator Numpad layouts.
 * When Auto-Correct is OFF (default), never performs auto-correct, word replacement,
 * or forced auto-capitalization. Every committed key is strictly verbatim.
 */
class KeyboardStateController(
    private val doubleTapThresholdMs: Long = DEFAULT_DOUBLE_TAP_MS
) {
    var mode: KeyboardMode = KeyboardMode.VOICE
        private set

    var shiftState: ShiftState = ShiftState.LOWERCASE
        private set

    var keyPage: KeyPage = KeyPage.LETTERS
        private set

    private var lastShiftTapMs: Long = -1L

    fun switchToTyping() {
        mode = KeyboardMode.TYPING
    }

    fun switchToVoice() {
        mode = KeyboardMode.VOICE
    }

    fun setPage(page: KeyPage) {
        keyPage = page
        if (page != KeyPage.LETTERS) {
            shiftState = ShiftState.LOWERCASE
        }
    }

    fun applyAutoCapIfLowercase() {
        if (keyPage == KeyPage.LETTERS && shiftState == ShiftState.LOWERCASE) {
            shiftState = ShiftState.SHIFT_ONCE
        }
    }

    fun onShiftTap(nowMs: Long): ShiftState {
        if (keyPage == KeyPage.SYMBOLS_1) {
            keyPage = KeyPage.SYMBOLS_2
            return shiftState
        }
        if (keyPage == KeyPage.SYMBOLS_2) {
            keyPage = KeyPage.SYMBOLS_1
            return shiftState
        }

        val isDoubleTap = lastShiftTapMs >= 0L && (nowMs - lastShiftTapMs) in 0L..doubleTapThresholdMs
        shiftState = when (shiftState) {
            ShiftState.CAPS_LOCK -> {
                lastShiftTapMs = -1L
                ShiftState.LOWERCASE
            }
            ShiftState.SHIFT_ONCE -> {
                if (isDoubleTap) {
                    lastShiftTapMs = -1L
                    ShiftState.CAPS_LOCK
                } else {
                    lastShiftTapMs = -1L
                    ShiftState.LOWERCASE
                }
            }
            ShiftState.LOWERCASE -> {
                lastShiftTapMs = nowMs
                ShiftState.SHIFT_ONCE
            }
        }
        return shiftState
    }

    /**
     * Returns the exact literal character(s) to commit via InputConnection.commitText(text, 1).
     */
    fun resolveAndConsumeKeyText(rawKey: String): String {
        val result = displayLabelForKey(rawKey)
        if (keyPage == KeyPage.LETTERS && shiftState == ShiftState.SHIFT_ONCE && rawKey.length == 1 && rawKey[0].isLetter()) {
            shiftState = ShiftState.LOWERCASE
        }
        return result
    }

    fun displayLabelForKey(rawKey: String): String {
        return if (keyPage == KeyPage.LETTERS && shiftState != ShiftState.LOWERCASE && rawKey.length == 1 && rawKey[0].isLetter()) {
            rawKey.uppercase()
        } else {
            rawKey
        }
    }

    fun resetToDefaultVoice() {
        mode = KeyboardMode.VOICE
        keyPage = KeyPage.LETTERS
        shiftState = ShiftState.LOWERCASE
        lastShiftTapMs = -1L
    }

    companion object {
        const val DEFAULT_DOUBLE_TAP_MS = 400L

        // Top-right corner digit hints and long-press digits on Row 1 (Gboard layout).
        val TOP_ROW_DIGIT_HINTS: Map<String, String> = mapOf(
            "q" to "1",
            "w" to "2",
            "e" to "3",
            "r" to "4",
            "t" to "5",
            "y" to "6",
            "u" to "7",
            "i" to "8",
            "o" to "9",
            "p" to "0"
        )

        // Gboard 4-row QWERTY (no separate number row!).
        val LETTER_ROW_1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
        val LETTER_ROW_2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
        val LETTER_ROW_3 = listOf("z", "x", "c", "v", "b", "n", "m")

        // Symbols page 1 (?123)
        val SYM1_ROW_1 = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
        val SYM1_ROW_2 = listOf("@", "#", "₹", "_", "&", "-", "+", "(", ")", "/")
        val SYM1_ROW_3 = listOf("*", "\"", "'", ":", ";", "!", "?")

        // Symbols page 2 (=\<)
        val SYM2_ROW_1 = listOf("~", "`", "|", "•", "√", "π", "÷", "×", "₹", "$")
        val SYM2_ROW_2 = listOf("€", "£", "¥", "^", "°", "=", "{", "}", "\\", "%")
        val SYM2_ROW_3 = listOf("😊", "👍", "🙏", "❤️", "😂", "🔥", "✓")
    }
}
