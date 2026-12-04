package tech.capullo.telecloudradio.ui.player

import tech.capullo.telecloudradio.data.TrackKey

/**
 * The playlist index to play after the player failed on [failed]; null when nothing follows.
 *
 * [current] is the index PlayerViewModel is on (-1: its track is not in the queue), [advance] the
 * one a natural end of track leads to (null: none). The failed track is the current one, except
 * when the player moved into the track staged behind it and gave up at once, because the load of
 * that file had failed ahead of time: the failure then reaches the view model before its
 * controller reports the advance, and the failed track is the one in the [advance] slot. Going on
 * from [current] there, as a plain NEXT does, starts the unreadable track a second time. The
 * queue allows duplicates, so the failed track is looked for in these two slots only.
 */
internal fun indexAfterFailedTrack(
    failed: TrackKey,
    size: Int,
    keyAt: (Int) -> TrackKey,
    current: Int,
    advance: Int?,
    repeatAll: Boolean,
): Int? {
    val onCurrent = current in 0 until size && keyAt(current) == failed
    val from = if (!onCurrent && advance != null && keyAt(advance) == failed) advance else current
    val next = from + 1
    return when {
        next < size -> next
        repeatAll && size > 0 -> 0
        else -> null
    }
}
