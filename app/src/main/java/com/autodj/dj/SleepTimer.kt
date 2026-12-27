package com.autodj.dj

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Pauses the set after a while, or where the song playing would mix into the next, fading out before it does.
 * The engine asks it on every tick; times are of the clock that also runs while the phone sleeps.
 */
class SleepTimer {
    /** When it pauses; [endsAt] null is after the song playing. */
    data class Sleep(val endsAt: Long?)

    private val _state = MutableStateFlow<Sleep?>(null)
    val state: StateFlow<Sleep?> = _state

    /** Seconds the fade under way started from; null before it. */
    private var fadeFrom: Double? = null
    private var volume = 1f

    fun set(sleep: Sleep?) {
        _state.value = sleep
        fadeFrom = null
        volume = 1f
    }

    fun inMinutes(minutes: Int, now: Long) = set(Sleep(now + minutes * 60_000L))

    /** A timer that ran out with nothing playing has nothing left to do. */
    fun expire(now: Long) {
        if ((_state.value?.endsAt ?: return) <= now) set(null)
    }

    /**
     * How loud the set is now, or null when it is time to pause. [songLeft] is the seconds until the playing
     * song's mix out begins, null when that isn't known now; [mixing] says that mix has begun.
     */
    fun step(now: Long, songLeft: Double?, mixing: Boolean): Float? {
        val s = _state.value ?: return 1f
        val left = when {
            s.endsAt != null -> (s.endsAt - now) / 1000.0
            // Too late for the song on its way out: it is after the one coming in. Unless it is fading already.
            mixing -> if (fadeFrom != null) 0.0 else return 1f
            else -> songLeft ?: return volume
        }
        if (left <= END_SEC) {
            set(null)
            return null
        }
        val fade = if (s.endsAt != null) FADE_SEC else SONG_FADE_SEC
        if (left >= fade && fadeFrom == null) return 1f
        val from = fadeFrom ?: left.also { fadeFrom = it }
        val x = (left / from).coerceIn(0.0, 1.0).toFloat()
        volume = x * x
        return volume
    }

    companion object {
        const val FADE_SEC = 30.0
        const val SONG_FADE_SEC = 12.0
        private const val END_SEC = 0.1

        /** Whole minutes left, as a clock shows them: 30 at the start, 1 in the last. */
        fun minutesLeft(endsAt: Long, now: Long): Int = ((endsAt - now + 59_999) / 60_000).toInt().coerceAtLeast(0)
    }
}
