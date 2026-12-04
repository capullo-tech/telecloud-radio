package tech.capullo.telecloudradio.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule of the silence watchdog, [SilenceWatch]. Times are elapsedRealtime values; [T0] is an
 * arbitrary moment long after boot, as on a phone.
 */
class SilenceWatchTest {

    private val watch = SilenceWatch()

    @Test
    fun `a track that never sends audible PCM is skipped when the limit has passed`() {
        watch.trackStarted(T0)

        assertFalse(watch.shouldSkip(isPlaying = true, lastAudibleMs = 0L, nowMs = T0 + LIMIT))
        assertTrue(watch.shouldSkip(isPlaying = true, lastAudibleMs = 0L, nowMs = T0 + LIMIT + 1))
    }

    /** The buffers of the track before must not count for the new one: its own limit runs. */
    @Test
    fun `a silent track after an audible one is skipped the limit after its own start`() {
        watch.trackStarted(T0)
        val nextStart = T0 + 200_000
        val lastAudible = nextStart - 20
        watch.trackStarted(nextStart)

        assertFalse(watch.shouldSkip(true, lastAudible, nextStart + LIMIT))
        assertTrue(watch.shouldSkip(true, lastAudible, nextStart + LIMIT + 1))
    }

    @Test
    fun `a track that goes silent is skipped the limit after its last audible buffer`() {
        watch.trackStarted(T0)
        val lastAudible = T0 + 60_000

        assertFalse(watch.shouldSkip(true, lastAudible, lastAudible + LIMIT))
        assertTrue(watch.shouldSkip(true, lastAudible, lastAudible + LIMIT + 1))
    }

    @Test
    fun `a track is skipped once, and the next track can be skipped again`() {
        watch.trackStarted(T0)
        assertTrue(watch.shouldSkip(true, 0L, T0 + LIMIT + 1_000))
        assertFalse(watch.shouldSkip(true, 0L, T0 + LIMIT + 2_000))
        assertFalse(watch.shouldSkip(true, 0L, T0 + LIMIT + 60_000))

        val nextStart = T0 + LIMIT + 61_000
        watch.trackStarted(nextStart)
        assertTrue(watch.shouldSkip(true, 0L, nextStart + LIMIT + 1))
    }

    @Test
    fun `nothing is skipped while the player does not play`() {
        watch.trackStarted(T0)

        assertFalse(watch.shouldSkip(isPlaying = false, T0 + 1_000, T0 + 600_000))
    }

    /**
     * Item AB, seen on a razr: a track that plays, a pause of 25 s, Play, and a tick of the
     * watchdog 0.09 s later, before the first buffer after the pause reached the sink. The last
     * audible buffer is then 25 s old, and the track was skipped as corrupt.
     */
    @Test
    fun `a good track is not skipped at the Play that follows a long pause`() {
        watch.trackStarted(T0)
        val pausedAt = T0 + 30_000
        val lastAudible = pausedAt + 300 // the tail that drains after the pause
        assertFalse(watch.shouldSkip(false, lastAudible, pausedAt + 10_000))

        val playAt = pausedAt + 25_000
        watch.playingAgain(playAt)

        assertFalse(watch.shouldSkip(true, lastAudible, playAt + 90))
        // The first buffer after the pause has arrived: the track goes on as any audible one.
        assertFalse(watch.shouldSkip(true, playAt + 150, playAt + 1_090))
    }

    /** The pause must not blind the watchdog: a silent track is skipped the limit after Play. */
    @Test
    fun `a silent track that was paused is skipped the limit after the Play`() {
        watch.trackStarted(T0)
        val playAt = T0 + 3_000 + 12_000 // paused 3 s into the track, for 12 s
        watch.playingAgain(playAt)

        assertFalse(watch.shouldSkip(true, 0L, playAt + 500))
        assertFalse(watch.shouldSkip(true, 0L, playAt + LIMIT))
        assertTrue(watch.shouldSkip(true, 0L, playAt + LIMIT + 1))
    }

    /** 0 is "never": a service whose player has not started a track has nothing to skip. */
    @Test
    fun `nothing is skipped before the first track`() {
        assertFalse(SilenceWatch().shouldSkip(isPlaying = true, lastAudibleMs = 0L, nowMs = T0))
    }

    private companion object {
        const val T0 = 5_000_000L
        const val LIMIT = SilenceWatch.SILENT_SKIP_MS
    }
}
