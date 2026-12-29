package com.voiceflow.keyboard.ime

/**
 * Pure Kotlin state machine managing QWERTY Type→Lang buffering, editing, and submission.
 * Keeps manual typing strictly instant and verbatim when disabled.
 */
class TypeTranslateController {

    var isEnabled: Boolean = false
        private set

    var isTranslating: Boolean = false
        private set

    private val bufferBuilder = StringBuilder()

    val bufferText: String
        get() = bufferBuilder.toString()

    fun setEnabled(enabled: Boolean) {
        isEnabled = enabled
        if (!enabled) {
            isTranslating = false
        }
    }

    fun toggle(): Boolean {
        setEnabled(!isEnabled)
        return isEnabled
    }

    fun append(text: String) {
        if (!isEnabled || text.isEmpty()) return
        bufferBuilder.append(text)
    }

    fun backspace(): Boolean {
        if (!isEnabled || bufferBuilder.isEmpty()) return false
        // Remove full Unicode code point (e.g. surrogate-pair emoji) cleanly.
        val lastCodePoint = Character.codePointBefore(bufferBuilder, bufferBuilder.length)
        val count = Character.charCount(lastCodePoint)
        bufferBuilder.delete(bufferBuilder.length - count, bufferBuilder.length)
        return true
    }

    fun replaceTrailingWord(originalLength: Int, replacementWithDelimiter: String) {
        if (!isEnabled) return
        val safeLen = originalLength.coerceIn(0, bufferBuilder.length)
        bufferBuilder.delete(bufferBuilder.length - safeLen, bufferBuilder.length)
        bufferBuilder.append(replacementWithDelimiter)
    }

    fun clear() {
        bufferBuilder.setLength(0)
        isTranslating = false
    }

    fun beginTranslation(): String? {
        if (!isEnabled || isTranslating) return null
        val text = bufferBuilder.toString().trim()
        if (text.isEmpty()) return null
        isTranslating = true
        return text
    }

    fun completeTranslationSuccess() {
        isTranslating = false
        bufferBuilder.setLength(0)
    }

    fun completeTranslationFailure() {
        // Keep typed text in buffer so the user never loses what they wrote.
        isTranslating = false
    }
}
