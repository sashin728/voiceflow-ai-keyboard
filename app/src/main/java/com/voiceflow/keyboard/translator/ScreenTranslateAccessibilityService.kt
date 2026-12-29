package com.voiceflow.keyboard.translator

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * On-demand AccessibilityService used strictly when the user explicitly taps the
 * VaaniFlow Floating Translate Bubble. Never logs, stores, or uploads screen content passively.
 */
class ScreenTranslateAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Strictly on-demand: we do NOT read or transmit text on passive events.
    }

    override fun onInterrupt() {
        // No continuous feedback active.
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    /**
     * Extracts readable visible message text from the currently active app window.
     * Prefers the most recent substantive text nodes so chat apps return the latest messages.
     */
    fun extractLatestVisibleText(): String {
        val root = rootInActiveWindow ?: return ""
        val chunks = LinkedHashSet<String>()
        try {
            collectReadableText(root, chunks, depth = 0)
        } finally {
            @Suppress("DEPRECATION")
            try {
                root.recycle()
            } catch (_: Exception) {
            }
        }
        if (chunks.isEmpty()) return ""

        // Take the most recent/bottom-most lines (up to ~1400 chars) which represent the latest visible chat text.
        val ordered = chunks.toList().filter { it.length >= 2 }
        val tail = mutableListOf<String>()
        var totalChars = 0
        for (item in ordered.asReversed()) {
            if (totalChars + item.length > 1400 && tail.isNotEmpty()) break
            tail.add(item)
            totalChars += item.length + 1
        }
        return tail.asReversed().joinToString("\n").trim()
    }

    private fun collectReadableText(
        node: AccessibilityNodeInfo?,
        output: LinkedHashSet<String>,
        depth: Int
    ) {
        if (node == null || depth > 24 || output.size >= 80) return
        val pkg = node.packageName?.toString().orEmpty()
        // Never scrape VaaniFlow's own overlay/keyboard or system UI chrome.
        if (pkg == packageName || pkg == "com.android.systemui") return

        if (node.isVisibleToUser) {
            val text = node.text?.toString()?.trim()
            if (!text.isNullOrEmpty() && !isNoiseText(text)) {
                output.add(text)
            }
        }

        val childCount = node.childCount
        for (i in 0 until childCount) {
            val child = try {
                node.getChild(i)
            } catch (_: Exception) {
                null
            } ?: continue
            try {
                collectReadableText(child, output, depth + 1)
            } finally {
                @Suppress("DEPRECATION")
                try {
                    child.recycle()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun isNoiseText(text: String): Boolean {
        if (text.length == 1 && !text[0].isLetterOrDigit()) return true
        // Skip pure clock timestamps like "10:25 AM" or "22:14".
        return TIME_STAMP_REGEX.matches(text)
    }

    companion object {
        private val TIME_STAMP_REGEX = Regex("""^\d{1,2}:\d{2}(\s?[AaPp][Mm])?$""")

        @Volatile
        private var instance: ScreenTranslateAccessibilityService? = null

        fun isConnected(): Boolean = instance != null

        fun captureVisibleScreenText(): String? = instance?.extractLatestVisibleText()
    }
}
