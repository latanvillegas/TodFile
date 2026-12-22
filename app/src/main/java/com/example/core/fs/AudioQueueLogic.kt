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
}
