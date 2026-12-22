package com.example.media

import android.os.Handler
import android.os.Looper
import androidx.media3.common.Player
import com.example.core.fs.MediaSlot
import com.example.core.fs.PlaybackArbiter
import com.example.core.fs.PlaybackObservationAction
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

class PlaybackRegistration internal constructor(
    val slot: MediaSlot,
    val token: Long,
    internal val released: AtomicBoolean
)

/**
 * Lightweight in-process adapter over [PlaybackArbiter] for Media3 [Player] instances.
 * - Retains only [WeakReference] to each player (never Activities, Services, or released players).
 * - Dispatches pause calls on the target player's own application Looper.
 * - Never starts or binds TodFilesAudioService to inspect state.
 */
object PlaybackCoordinator {

    private val arbiter = PlaybackArbiter()

    fun register(slot: MediaSlot, player: Player): PlaybackRegistration {
        val playerRef = WeakReference(player)
        val looper = player.applicationLooper
        val handler = Handler(looper)
        val released = AtomicBoolean(false)

        val pauseAction: () -> Unit = {
            val pauseRunnable = Runnable {
                if (released.get()) return@Runnable
                val target = playerRef.get() ?: return@Runnable
                if (target.isPlaying || target.playWhenReady) {
                    target.pause()
                }
            }
            if (Looper.myLooper() == looper) {
                pauseRunnable.run()
            } else {
                handler.post(pauseRunnable)
            }
        }

        val token = arbiter.register(slot, pauseAction)
        return PlaybackRegistration(slot = slot, token = token, released = released)
    }

    fun unregister(registration: PlaybackRegistration) {
        registration.released.set(true)
        arbiter.unregister(registration.slot, registration.token)
    }

    fun requestPlaybackStart(registration: PlaybackRegistration): Boolean {
        if (registration.released.get()) return false
        return arbiter.requestPlaybackStart(registration.slot, registration.token)
    }

    fun onPlaybackObserved(registration: PlaybackRegistration): PlaybackObservationAction {
        if (registration.released.get()) return PlaybackObservationAction.KEEP_PLAYING
        return arbiter.onPlaybackObserved(registration.slot, registration.token)
    }

    fun onPlaybackStopped(registration: PlaybackRegistration) {
        if (registration.released.get()) return
        arbiter.onPlaybackStopped(registration.slot, registration.token)
    }
}
