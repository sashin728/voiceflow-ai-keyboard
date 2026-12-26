package com.voiceflow.keyboard

import com.voiceflow.keyboard.ime.MultiTouchEvent
import com.voiceflow.keyboard.ime.MultiTouchKeyTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiTouchKeyTrackerTest {

    @Test
    fun rapidTwoThumbOverlapImmediatelyCommitsFirstKeyAndNeverDropsKeys() {
        val tracker = MultiTouchKeyTracker<String>()
        val committed = mutableListOf<String>()

        fun apply(events: List<MultiTouchEvent<String>>) {
            events.filterIsInstance<MultiTouchEvent.Commit<String>>().forEach {
                committed.add(it.key)
            }
        }

        // Thumb 1 presses 't'
        apply(tracker.onPointerDown(0, "t"))
        // Thumb 2 presses 'h' BEFORE thumb 1 lifts -> 't' flushes immediately!
        apply(tracker.onPointerDown(1, "h"))
        assertEquals(listOf("t"), committed)

        // Thumb 1 lifts -> must NOT double-commit 't'
        apply(tracker.onPointerUp(0))
        assertEquals(listOf("t"), committed)

        // Thumb 1 presses 'e' BEFORE thumb 2 lifts -> 'h' flushes immediately!
        apply(tracker.onPointerDown(0, "e"))
        assertEquals(listOf("t", "h"), committed)

        // Thumb 2 lifts -> no double-commit
        apply(tracker.onPointerUp(1))
        // Thumb 1 lifts -> 'e' commits cleanly
        apply(tracker.onPointerUp(0))
        assertEquals(listOf("t", "h", "e"), committed)
    }

    @Test
    fun longPressSuppressesDuplicateCommitOnRelease() {
        val tracker = MultiTouchKeyTracker<String>()
        tracker.onPointerDown(0, "q")

        val lpEvents = tracker.onLongPress(0)
        assertTrue(lpEvents.any { it is MultiTouchEvent.LongPress && it.key == "q" })

        val upEvents = tracker.onPointerUp(0)
        assertTrue("Releasing after long-press must not commit letter again", upEvents.none { it is MultiTouchEvent.Commit })
    }

    @Test
    fun slidingToNeighborKeyCommitsTargetKeyOnRelease() {
        val tracker = MultiTouchKeyTracker<String>()
        tracker.onPointerDown(0, "e")
        val moveEvents = tracker.onPointerMove(0, "r")
        assertTrue(moveEvents.any { it is MultiTouchEvent.Highlight && it.key == "r" })

        val upEvents = tracker.onPointerUp(0)
        val commit = upEvents.filterIsInstance<MultiTouchEvent.Commit<String>>().single()
        assertEquals("r", commit.key)
    }

    @Test
    fun nonFlushableKeyLikeBackspaceIsNotAutoCommittedOnOverlap() {
        val tracker = MultiTouchKeyTracker<String>()
        tracker.onPointerDown(0, "DEL")
        val overlap = tracker.onPointerDown(1, "a") { it != "DEL" }
        assertTrue(overlap.none { it is MultiTouchEvent.Commit })
    }
}
