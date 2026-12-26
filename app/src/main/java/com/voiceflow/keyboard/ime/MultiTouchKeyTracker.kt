package com.voiceflow.keyboard.ime

data class ActivePointerKey<K>(
    val pointerId: Int,
    val key: K,
    val longPressTriggered: Boolean = false
)

sealed interface MultiTouchEvent<out K> {
    data class Highlight<K>(val key: K?) : MultiTouchEvent<K>
    data class Commit<K>(val key: K, val fromLongPress: Boolean = false) : MultiTouchEvent<K>
    data class LongPress<K>(val key: K) : MultiTouchEvent<K>
}

/**
 * Pure multi-touch pointer tracker enabling fast Gboard-like two-thumb overlap typing.
 * When a second thumb touches a new key before the first thumb lifts, the previous key is
 * immediately committed so zero keystrokes are ever dropped or reordered.
 */
class MultiTouchKeyTracker<K> {

    private val activePointers = LinkedHashMap<Int, ActivePointerKey<K>>()

    fun activeKey(): K? = activePointers.values.lastOrNull()?.key

    fun hasPointer(pointerId: Int): Boolean = activePointers.containsKey(pointerId)

    fun activePointerCount(): Int = activePointers.size

    fun onPointerDown(
        pointerId: Int,
        key: K,
        allowOverlapCommit: (K) -> Boolean = { true }
    ): List<MultiTouchEvent<K>> {
        val events = mutableListOf<MultiTouchEvent<K>>()

        // Rapid two-thumb overlap: flush & commit earlier un-released key immediately!
        val toFlush = activePointers.entries
            .filter { it.key != pointerId && !it.value.longPressTriggered && allowOverlapCommit(it.value.key) }
            .toList()
        for ((existingId, existingState) in toFlush) {
            activePointers.remove(existingId)
            events.add(MultiTouchEvent.Commit(existingState.key, fromLongPress = false))
        }

        activePointers[pointerId] = ActivePointerKey(pointerId, key, longPressTriggered = false)
        events.add(MultiTouchEvent.Highlight(key))
        return events
    }

    fun onPointerMove(pointerId: Int, key: K?): List<MultiTouchEvent<K>> {
        val current = activePointers[pointerId] ?: return emptyList()
        if (current.longPressTriggered || key == null || key == current.key) return emptyList()
        activePointers[pointerId] = current.copy(key = key)
        return listOf(MultiTouchEvent.Highlight(activeKey()))
    }

    fun onLongPress(pointerId: Int): List<MultiTouchEvent<K>> {
        val current = activePointers[pointerId] ?: return emptyList()
        if (current.longPressTriggered) return emptyList()
        activePointers[pointerId] = current.copy(longPressTriggered = true)
        return listOf(
            MultiTouchEvent.LongPress(current.key),
            MultiTouchEvent.Highlight(activeKey())
        )
    }

    fun onPointerUp(pointerId: Int): List<MultiTouchEvent<K>> {
        val removed = activePointers.remove(pointerId) ?: return emptyList()
        val events = mutableListOf<MultiTouchEvent<K>>()
        if (!removed.longPressTriggered) {
            events.add(MultiTouchEvent.Commit(removed.key, fromLongPress = false))
        }
        events.add(MultiTouchEvent.Highlight(activeKey()))
        return events
    }

    fun clear(): List<MultiTouchEvent<K>> {
        if (activePointers.isEmpty()) return emptyList()
        activePointers.clear()
        return listOf(MultiTouchEvent.Highlight(null))
    }
}
