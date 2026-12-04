package tech.capullo.telecloudradio.player

/**
 * The rule of PlaybackService's silence watchdog: a track that plays but sends no audible PCM for
 * [SILENT_SKIP_MS] is skipped, once. The service asks [shouldSkip] at every tick of its loop.
 *
 * The time without audible PCM is counted from the latest of three moments: the last audible
 * buffer ([SilenceWatchdogSink.lastAudibleElapsedMs]), the start of the track, and the last change
 * of the player from not playing to playing. The third one is for a pause: nothing reaches the
 * sink while the player is paused, so after a pause longer than the limit the last audible buffer
 * is that old at the moment of the Play, and a tick that came before the first new buffer skipped
 * a good track as corrupt (razr, 2026-12-04: once in 18 resumes, 0.09 s after a Play that followed
 * a pause of 25 s). A track that really is silent is still skipped, the limit after the Play.
 *
 * All times are SystemClock.elapsedRealtime() values and come from the caller, so that the rule
 * runs in a unit test. 0 stands for "never". Not thread-safe: the service calls it on the main
 * thread only.
 */
internal class SilenceWatch {
    private var countFromMs = 0L
    private var skipped = false

    /** A new item is the current one (a jump, a gapless advance, a crossfade's promotion). */
    fun trackStarted(nowMs: Long) {
        countFromMs = nowMs
        skipped = false
    }

    /** The player plays again after a pause or a stall. */
    fun playingAgain(nowMs: Long) {
        countFromMs = nowMs
    }

    /** One tick of the watchdog. True when the current track is to be skipped: once per track. */
    fun shouldSkip(isPlaying: Boolean, lastAudibleMs: Long, nowMs: Long): Boolean {
        if (skipped || !isPlaying) return false
        val silentSinceMs = maxOf(lastAudibleMs, countFromMs)
        if (silentSinceMs <= 0L || nowMs - silentSinceMs <= SILENT_SKIP_MS) return false
        skipped = true
        return true
    }

    companion object {
        /**
         * How long a playing track may go without any audible PCM before it is judged undecodable
         * and skipped. 8 s clears normal buffering and short silent intros and still cuts a dead
         * track quickly (chosen with the watchdog, not measured). Shorter, and a quiet intro is
         * skipped; longer, and every listener hears that much more of nothing.
         */
        const val SILENT_SKIP_MS = 8000L
    }
}
