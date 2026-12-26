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
    SYMBOLS_2
}

/**
 * Pure Kotlin state machine for the built-in QWERTY keyboard.
 * STRICT RULE: Never performs auto-correct, word replacement, spell-check substitution,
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
     * Never alters spelling, spacing, or capitalization except when Shift/CapsLock is explicitly active.
     */
    fun resolveAndConsumeKeyText(rawKey: String): String {
        val result = displayLabelForKey(rawKey)
        if (keyPage == KeyPage.LETTERS && shiftState == ShiftState.SHIFT_ONCE && rawKey.length == 1 && rawKey[0].isLetter()) {
            shiftState = ShiftState.LOWERCASE
        }
        return result
    }

    /**
     * Returns the label shown on keycap & preview popup without consuming SHIFT_ONCE.
     */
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

        val NUMBER_ROW = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")

        val LETTER_ROW_1 = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p")
        val LETTER_ROW_2 = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l")
        val LETTER_ROW_3 = listOf("z", "x", "c", "v", "b", "n", "m")

        val SYM1_ROW_1 = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
        val SYM1_ROW_2 = listOf("@", "#", "₹", "_", "&", "-", "+", "(", ")", "/")
        val SYM1_ROW_3 = listOf("*", "\"", "'", ":", ";", "!", "?")

        val SYM2_ROW_1 = listOf("~", "`", "|", "•", "√", "π", "÷", "×", "₹", "$")
        val SYM2_ROW_2 = listOf("€", "£", "¥", "^", "°", "=", "{", "}", "\\", "%")
        val SYM2_ROW_3 = listOf("😊", "👍", "🙏", "❤️", "😂", "🔥", "✓")
    }
}
