package com.voiceflow.keyboard.data.gemini

import org.json.JSONArray
import org.json.JSONObject

data class MeetingNotesResult(
    val title: String,
    val summary: String,
    val keyPoints: List<String>,
    val actionItems: List<String>,
    val transcript: String
)

object MeetingNotesParser {

    fun parse(rawResponse: String): MeetingNotesResult {
        val trimmed = rawResponse.trim()
        if (trimmed.isEmpty()) {
            return MeetingNotesResult("", "", emptyList(), emptyList(), "")
        }

        val jsonCandidate = stripMarkdownFences(trimmed)
        return try {
            val obj = extractJsonObject(jsonCandidate)
            val title = obj.optString("title").trim()
            val summary = obj.optString("summary").trim()
            val keyPoints = extractStringList(obj.optJSONArray("key_points"))
            val actionItems = extractStringList(obj.optJSONArray("action_items"))
            val transcript = obj.optString("transcript").trim()
                .ifEmpty { if (summary.isNotEmpty()) summary else trimmed }

            MeetingNotesResult(
                title = title.ifEmpty { "Meeting Notes" },
                summary = summary.ifEmpty { transcript.take(300) },
                keyPoints = keyPoints,
                actionItems = actionItems,
                transcript = transcript
            )
        } catch (_: Exception) {
            // Graceful fallback if a custom model returns prose instead of strict JSON.
            MeetingNotesResult(
                title = "Meeting Notes",
                summary = trimmed.take(320),
                keyPoints = emptyList(),
                actionItems = emptyList(),
                transcript = trimmed
            )
        }
    }

    private fun stripMarkdownFences(text: String): String {
        val fenceRegex = Regex("^```(?:json)?\\s*\\n?(.*?)\\n?```$", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val match = fenceRegex.matchEntire(text.trim())
        return match?.groupValues?.get(1)?.trim() ?: text
    }

    private fun extractJsonObject(text: String): JSONObject {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return JSONObject(text.substring(start, end + 1))
        }
        return JSONObject(text)
    }

    private fun extractStringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optString(i).trim()
                if (item.isNotEmpty()) add(item)
            }
        }
    }

    fun formatShareText(
        title: String,
        summary: String,
        keyPoints: List<String>,
        actionItems: List<String>,
        transcript: String
    ): String {
        return buildString {
            appendLine(title.ifBlank { "VaaniFlow Meeting Notes" })
            appendLine()
            if (summary.isNotBlank()) {
                appendLine("Summary:")
                appendLine(summary.trim())
                appendLine()
            }
            if (keyPoints.isNotEmpty()) {
                appendLine("Key Points:")
                keyPoints.forEach { appendLine("• $it") }
                appendLine()
            }
            if (actionItems.isNotEmpty()) {
                appendLine("Action Items:")
                actionItems.forEach { appendLine("☐ $it") }
                appendLine()
            }
            if (transcript.isNotBlank()) {
                appendLine("Full Clean Transcript:")
                append(transcript.trim())
            }
        }.trim()
    }
}
