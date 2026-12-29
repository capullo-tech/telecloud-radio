package tech.capullo.telecloudradio.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tech.capullo.telecloudradio.data.TrackKey

class FailedTrackTest {

    private val played = TrackKey(1, 10)
    private val unreadable = TrackKey(1, 11)
    private val after = TrackKey(1, 12)
    private val queue = listOf(played, unreadable, after)

    private fun next(
        failed: TrackKey,
        current: Int,
        advance: Int?,
        repeatAll: Boolean = false,
        queue: List<TrackKey> = this.queue,
    ) = indexAfterFailedTrack(failed, queue.size, queue::get, current, advance, repeatAll)

    @Test
    fun `an unreadable staged track is passed over, not started again`() {
        // The razr's case: the view model is still on the track that played when the player has
        // already moved into the staged one and failed. A NEXT from here gave index 1 again: a
        // second failure for the same file, and the wrong track counted twice.
        assertEquals(2, next(failed = unreadable, current = 0, advance = 1))
    }

    @Test
    fun `a failure of the current track goes on with the next one`() {
        assertEquals(1, next(failed = played, current = 0, advance = 1))
        // The controller's advance came first: the view model is on the failed track already.
        assertEquals(2, next(failed = unreadable, current = 1, advance = 2))
    }

    @Test
    fun `the end of the queue wraps with repeat all only`() {
        val two = listOf(played, unreadable)

        assertEquals(0, next(unreadable, current = 0, advance = 1, repeatAll = true, queue = two))
        assertNull(next(unreadable, current = 0, advance = 1, queue = two))
        assertNull(next(unreadable, current = 1, advance = null, queue = two))
    }

    @Test
    fun `a staged track that wraps to the start is passed over too`() {
        val wrapped = listOf(unreadable, after, played)

        assertEquals(1, next(unreadable, current = 2, advance = 0, repeatAll = true, wrapped))
    }

    @Test
    fun `repeat one leaves the failed track like a NEXT does`() {
        // The advance slot is the current track itself.
        assertEquals(2, next(failed = unreadable, current = 1, advance = 1))
    }

    @Test
    fun `the current slot comes first when the queue holds the failed track twice`() {
        val twice = listOf(unreadable, played, after, unreadable)

        // The last entry failed as the current track; the same track is also what follows it.
        // That entry gets its own turn (and its own failure), as any queue entry does.
        assertEquals(0, next(unreadable, current = 3, advance = 0, repeatAll = true, queue = twice))
        // A current track that failed while the same track sits elsewhere in the queue.
        assertEquals(2, next(failed = played, current = 1, advance = 2, queue = twice))
    }

    @Test
    fun `a current track that is not in the queue goes on like a NEXT`() {
        assertEquals(0, next(failed = TrackKey(9, 9), current = -1, advance = 0))
    }
}
