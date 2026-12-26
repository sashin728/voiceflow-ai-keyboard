package com.voiceflow.keyboard

import com.voiceflow.keyboard.data.gemini.MeetingNotesParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MeetingNotesParserTest {

    @Test
    fun parsesStrictMeetingJsonPayload() {
        val raw = """
            {
              "title": "Q4 Launch Sync",
              "summary": "Team aligned on the Friday release checklist and Hinglish onboarding copy.",
              "key_points": ["Beta build passed QA", "Docs ready for public repo"],
              "action_items": ["Sashin to tag v1.1.0", "Share APK link on WhatsApp"],
              "transcript": "Guys Friday release ke liye sab ready hai."
            }
        """.trimIndent()

        val parsed = MeetingNotesParser.parse(raw)
        assertEquals("Q4 Launch Sync", parsed.title)
        assertEquals("Team aligned on the Friday release checklist and Hinglish onboarding copy.", parsed.summary)
        assertEquals(listOf("Beta build passed QA", "Docs ready for public repo"), parsed.keyPoints)
        assertEquals(listOf("Sashin to tag v1.1.0", "Share APK link on WhatsApp"), parsed.actionItems)
        assertEquals("Guys Friday release ke liye sab ready hai.", parsed.transcript)
    }

    @Test
    fun stripsMarkdownJsonFencesCleanly() {
        val raw = """
            ```json
            {"title":"Design Review","summary":"Updated dark UI.","key_points":["Left icon added"],"action_items":["Ship APK"],"transcript":"Left side keyboard icon looks great."}
            ```
        """.trimIndent()

        val parsed = MeetingNotesParser.parse(raw)
        assertEquals("Design Review", parsed.title)
        assertEquals("Updated dark UI.", parsed.summary)
        assertEquals(1, parsed.keyPoints.size)
        assertEquals(1, parsed.actionItems.size)
    }

    @Test
    fun fallsBackGracefullyWhenModelReturnsPlainProse() {
        val raw = "We discussed moving the sprint demo to Tuesday at 11 AM."
        val parsed = MeetingNotesParser.parse(raw)
        assertEquals("Meeting Notes", parsed.title)
        assertEquals(raw, parsed.transcript)
        assertTrue(parsed.summary.contains("Tuesday"))
    }

    @Test
    fun formatsShareableTextCleanly() {
        val text = MeetingNotesParser.formatShareText(
            title = "Team Sync",
            summary = "Short summary.",
            keyPoints = listOf("Point A"),
            actionItems = listOf("Do B"),
            transcript = "Clean transcript."
        )
        assertTrue(text.contains("Team Sync"))
        assertTrue(text.contains("• Point A"))
        assertTrue(text.contains("☐ Do B"))
        assertTrue(text.contains("Clean transcript."))
    }
}
