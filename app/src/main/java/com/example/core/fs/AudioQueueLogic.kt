package com.example.core.fs

enum class RepeatMode {
    OFF,
    ALL,
    ONE
}

object AudioQueueLogic {

    fun nextIndex(
        currentIndex: Int,
        queueSize: Int,
        repeatMode: RepeatMode,
        shuffle: Boolean,
        randomPick: (Int) -> Int = { (currentIndex + 1) % queueSize }
    ): Int? {
        if (queueSize <= 0) return null
        if (repeatMode == RepeatMode.ONE) return currentIndex.coerceIn(0, queueSize - 1)
        if (shuffle && queueSize > 1) {
            var pick = randomPick(queueSize).coerceIn(0, queueSize - 1)
            if (pick == currentIndex) pick = (currentIndex + 1) % queueSize
            return pick
        }
        val next = currentIndex + 1
        return when {
            next < queueSize -> next
            repeatMode == RepeatMode.ALL -> 0
            else -> null
        }
    }

    fun previousIndex(
        currentIndex: Int,
        queueSize: Int,
        positionMs: Long,
        repeatMode: RepeatMode
    ): Int? {
        if (queueSize <= 0) return null
        if (positionMs > 3000L) return currentIndex.coerceIn(0, queueSize - 1)
        val prev = currentIndex - 1
        return when {
            prev >= 0 -> prev
            repeatMode == RepeatMode.ALL -> queueSize - 1
            else -> 0
        }
    }

    /**
     * Returns a bounded contiguous window centered around [currentIndex] when persisting
     * large queues so the active track and its resume position are never dropped or misaligned.
     */
    fun windowForPersistence(
        queuePaths: List<String>,
        currentIndex: Int,
        maxEntries: Int
    ): PersistedQueueWindow {
        if (queuePaths.isEmpty() || maxEntries <= 0) {
            return PersistedQueueWindow(emptyList(), 0, wasTruncated = queuePaths.isNotEmpty())
        }
        val safeCurrent = currentIndex.coerceIn(0, queuePaths.lastIndex)
        if (queuePaths.size <= maxEntries) {
            return PersistedQueueWindow(queuePaths, safeCurrent, wasTruncated = false)
        }
        val start = (safeCurrent - maxEntries / 2).coerceIn(0, queuePaths.size - maxEntries)
        val endExclusive = start + maxEntries
        return PersistedQueueWindow(
            paths = queuePaths.subList(start, endExclusive).toList(),
            index = safeCurrent - start,
            wasTruncated = true
        )
    }
}

data class PersistedQueueWindow(
    val paths: List<String>,
    val index: Int,
    val wasTruncated: Boolean
)

