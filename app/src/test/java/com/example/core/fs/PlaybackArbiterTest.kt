package com.example.core.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackArbiterTest {

    @Test
    fun requestPlaybackStart_coordinatesBidirectionallyWithoutPingPong() {
        val arbiter = PlaybackArbiter()
        var audioPausedCount = 0
        var videoPausedCount = 0

        val audioToken = arbiter.register(MediaSlot.AUDIO) { audioPausedCount++ }
        val videoToken = arbiter.register(MediaSlot.VIDEO) { videoPausedCount++ }

        assertTrue(arbiter.requestPlaybackStart(MediaSlot.VIDEO, videoToken))
        assertEquals(1, audioPausedCount)
        assertEquals(0, videoPausedCount)

        // Starting audio from MediaSession/Bluetooth/UI pauses active video (including PiP).
        assertTrue(arbiter.requestPlaybackStart(MediaSlot.AUDIO, audioToken))
        assertEquals(1, audioPausedCount)
        assertEquals(1, videoPausedCount)

        // Starting video again pauses active audio without bouncing back.
        assertTrue(arbiter.requestPlaybackStart(MediaSlot.VIDEO, videoToken))
        assertEquals(2, audioPausedCount)
        assertEquals(1, videoPausedCount)
    }

    @Test
    fun onPlaybackObserved_suppressesStaleOrAudioFocusCallbackWithoutPausingOwner() {
        val arbiter = PlaybackArbiter()
        var audioPausedCount = 0
        var videoPausedCount = 0

        val audioToken = arbiter.register(MediaSlot.AUDIO) { audioPausedCount++ }
        val videoToken = arbiter.register(MediaSlot.VIDEO) { videoPausedCount++ }

        // Audio starts and supersedes video.
        arbiter.requestPlaybackStart(MediaSlot.AUDIO, audioToken)
        assertEquals(1, videoPausedCount)

        // Late in-flight video onIsPlayingChanged(true) or focus regain must self-pause,
        // and must NOT counter-pause active audio.
        assertEquals(
            PlaybackObservationAction.PAUSE_SELF,
            arbiter.onPlaybackObserved(MediaSlot.VIDEO, videoToken)
        )
        assertEquals(0, audioPausedCount)

        // Explicit user request on video overrides ownership cleanly.
        assertTrue(arbiter.requestPlaybackStart(MediaSlot.VIDEO, videoToken))
        assertEquals(1, audioPausedCount)
        assertEquals(
            PlaybackObservationAction.KEEP_PLAYING,
            arbiter.onPlaybackObserved(MediaSlot.VIDEO, videoToken)
        )
    }

    @Test
    fun onPlaybackStopped_neverClearsOtherOwnerOrAutoResumes() {
        val arbiter = PlaybackArbiter()
        var audioPausedCount = 0
        var videoPausedCount = 0

        val audioToken = arbiter.register(MediaSlot.AUDIO) { audioPausedCount++ }
        val videoToken = arbiter.register(MediaSlot.VIDEO) { videoPausedCount++ }

        arbiter.requestPlaybackStart(MediaSlot.AUDIO, audioToken)
        // Video stopping as a consequence of audio taking over does not clear audio ownership.
        arbiter.onPlaybackStopped(MediaSlot.VIDEO, videoToken)
        assertEquals(
            PlaybackObservationAction.PAUSE_SELF,
            arbiter.onPlaybackObserved(MediaSlot.VIDEO, videoToken)
        )
        assertEquals(0, audioPausedCount)

        // Once audio stops, no player is automatically resumed; an observed video start is allowed.
        arbiter.onPlaybackStopped(MediaSlot.AUDIO, audioToken)
        assertEquals(
            PlaybackObservationAction.KEEP_PLAYING,
            arbiter.onPlaybackObserved(MediaSlot.VIDEO, videoToken)
        )
        assertEquals(1, audioPausedCount)
    }

    @Test
    fun staleTokensAndReRegistration_areSafelyIsolated() {
        val arbiter = PlaybackArbiter()
        var firstVideoPauses = 0
        var secondVideoPauses = 0
        var audioPauses = 0

        val audioToken = arbiter.register(MediaSlot.AUDIO) { audioPauses++ }
        val oldVideoToken = arbiter.register(MediaSlot.VIDEO) { firstVideoPauses++ }
        val newVideoToken = arbiter.register(MediaSlot.VIDEO) { secondVideoPauses++ }

        // Unregistering the superseded token must NOT evict the new registration.
        arbiter.unregister(MediaSlot.VIDEO, oldVideoToken)
        assertFalse(arbiter.requestPlaybackStart(MediaSlot.VIDEO, oldVideoToken))
        assertEquals(0, audioPauses)

        // New registration still receives pause commands and can take ownership.
        arbiter.requestPlaybackStart(MediaSlot.AUDIO, audioToken)
        assertEquals(0, firstVideoPauses)
        assertEquals(1, secondVideoPauses)

        assertTrue(arbiter.requestPlaybackStart(MediaSlot.VIDEO, newVideoToken))
        assertEquals(1, audioPauses)
    }

    @Test
    fun reentrantStopInsidePauseCallback_doesNotDeadlockOrPingPong() {
        val arbiter = PlaybackArbiter()
        var audioToken = 0L
        var videoToken = 0L
        var audioPaused = false
        var videoPaused = false

        audioToken = arbiter.register(MediaSlot.AUDIO) {
            audioPaused = true
            // Simulate synchronous ExoPlayer onPlayWhenReadyChanged(false) inside pause().
            arbiter.onPlaybackStopped(MediaSlot.AUDIO, audioToken)
        }
        videoToken = arbiter.register(MediaSlot.VIDEO) {
            videoPaused = true
            arbiter.onPlaybackStopped(MediaSlot.VIDEO, videoToken)
        }

        arbiter.requestPlaybackStart(MediaSlot.AUDIO, audioToken)
        assertTrue(videoPaused)
        assertFalse(audioPaused)

        arbiter.requestPlaybackStart(MediaSlot.VIDEO, videoToken)
        assertTrue(audioPaused)
    }
}
