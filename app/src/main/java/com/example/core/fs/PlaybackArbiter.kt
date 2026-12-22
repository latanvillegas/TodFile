package com.example.core.fs

enum class MediaSlot {
    AUDIO,
    VIDEO
}

enum class PlaybackObservationAction {
    KEEP_PLAYING,
    PAUSE_SELF
}

/**
 * Pure Kotlin, thread-safe bidirectional coordinator keeping audio and video players from playing
 * simultaneously within the same process.
 *
 * Design guarantees:
 * - Pre-start handoff (`requestPlaybackStart`) pauses the opposing slot before delegating `play()`.
 * - Observed callbacks (`onPlaybackObserved`) suppress stale/in-flight transitions and AudioFocus
 *   regains when the opposing slot already holds ownership, preventing mutual-pause ping-pong.
 * - Ownership tokens prevent disposed/stale players from pausing or evicting newly registered ones.
 * - Pause callbacks are always invoked outside the monitor lock to avoid deadlocks.
 * - Stopping or pausing one slot never auto-resumes the other slot.
 */
class PlaybackArbiter {

    private class SlotEntry(
        val token: Long,
        val pauseAction: () -> Unit,
        var suppressed: Boolean = false
    )

    private val lock = Any()
    private val entries = mutableMapOf<MediaSlot, SlotEntry>()
    private var nextToken = 1L
    private var activeOwner: MediaSlot? = null
    private var activeOwnerToken: Long = 0L

    fun register(slot: MediaSlot, pauseAction: () -> Unit): Long = synchronized(lock) {
        val token = nextToken++
        entries[slot] = SlotEntry(token = token, pauseAction = pauseAction)
        if (activeOwner == slot) {
            activeOwner = null
            activeOwnerToken = 0L
        }
        token
    }

    fun unregister(slot: MediaSlot, token: Long) {
        synchronized(lock) {
            val current = entries[slot] ?: return
            if (current.token != token) return
            entries.remove(slot)
            if (activeOwner == slot && activeOwnerToken == token) {
                activeOwner = null
                activeOwnerToken = 0L
            }
        }
    }

    /**
     * Claims ownership for an explicit playback start request (UI play, MediaSession, Bluetooth,
     * headset button, notification, or lockscreen) and returns true if the caller is active.
     * Pauses the opposing registered slot outside the lock.
     */
    fun requestPlaybackStart(slot: MediaSlot, token: Long): Boolean {
        val pauseOther: (() -> Unit)? = synchronized(lock) {
            val entry = entries[slot] ?: return false
            if (entry.token != token) return false
            entry.suppressed = false
            activeOwner = slot
            activeOwnerToken = token
            val otherSlot = slot.opposite()
            val other = entries[otherSlot]
            if (other != null) {
                other.suppressed = true
                other.pauseAction
            } else {
                null
            }
        }
        pauseOther?.invoke()
        return true
    }

    /**
     * Evaluates an effective playback-started observation reported by a player listener
     * (e.g., `onIsPlayingChanged(true)` or non-user-initiated `onPlayWhenReadyChanged(true)`).
     * Returns [PlaybackObservationAction.PAUSE_SELF] if the opposing slot actively owns playback
     * and already superseded this slot.
     */
    fun onPlaybackObserved(slot: MediaSlot, token: Long): PlaybackObservationAction {
        var pauseOther: (() -> Unit)? = null
        val action = synchronized(lock) {
            val entry = entries[slot] ?: return PlaybackObservationAction.KEEP_PLAYING
            if (entry.token != token) return PlaybackObservationAction.KEEP_PLAYING
            val otherSlot = slot.opposite()
            val other = entries[otherSlot]
            val otherActivelyOwns = activeOwner == otherSlot &&
                other != null &&
                other.token == activeOwnerToken
            if (entry.suppressed && otherActivelyOwns) {
                PlaybackObservationAction.PAUSE_SELF
            } else {
                entry.suppressed = false
                activeOwner = slot
                activeOwnerToken = token
                if (other != null) {
                    other.suppressed = true
                    pauseOther = other.pauseAction
                }
                PlaybackObservationAction.KEEP_PLAYING
            }
        }
        pauseOther?.invoke()
        return action
    }

    /**
     * Releases ownership when a player stops, pauses, finishes, or errors.
     * Never clears ownership belonging to the opposing slot and never auto-resumes it.
     */
    fun onPlaybackStopped(slot: MediaSlot, token: Long) {
        synchronized(lock) {
            val entry = entries[slot] ?: return
            if (entry.token != token) return
            if (activeOwner == slot && activeOwnerToken == token) {
                activeOwner = null
                activeOwnerToken = 0L
            }
        }
    }

    private fun MediaSlot.opposite(): MediaSlot = when (this) {
        MediaSlot.AUDIO -> MediaSlot.VIDEO
        MediaSlot.VIDEO -> MediaSlot.AUDIO
    }
}
