package tech.capullo.telecloudradio.player

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * The media session's player around this phone's player, for a phone that is silent after its
 * earphones or Bluetooth speaker disconnected while others still listen (DeviceSilence in
 * capullo-audio). The broadcast plays on for them, so the ExoPlayer keeps playing, but the
 * notification, the lock screen, a Bluetooth remote and the app must show Play, and a Play pressed
 * there must reach the earphones rule before the player.
 *
 * Silent is reported as a suppressed playback ([SILENT_HERE]), not as a pause: playWhenReady stays
 * true, so `isPlaying` is false and Media3 shows Play everywhere it looks (the session's
 * `showPlayButtonIfPlaybackIsSuppressed`, on by default: notification, platform session state,
 * the legacy play/pause action), while the service stays in the foreground: Media3 keeps a
 * MediaSessionService in the foreground on playWhenReady (MediaNotificationManager, 1.9.0), and
 * reporting a pause would let the system stop the broadcast that the others still hear. The one
 * place Media3 looks at playWhenReady alone is an earbud's play/pause key
 * (MediaSessionImpl.applyMediaButtonKeyEvent), which would turn into Pause for everybody: the
 * service's MediaSession.Callback takes that key while silent (PlaybackService.silentPlayPauseKey).
 *
 * A [ForwardingSimpleBasePlayer], not a ForwardingPlayer: its listeners hear the state [getState]
 * reports, every event of the wrapped player included, so the silence needs no listener wrapping
 * of its own, and [silenceChanged] tells them when only the silence changed. A Kotlin `by`
 * delegation of Player.Listener would drop every event but the overridden ones, because Kotlin
 * does not forward Java default methods.
 *
 * [onPlay] decides a Play: true when the press is used up (the sound is back on this phone and the
 * broadcast plays already), and the wrapped player is not told. Main thread only.
 */
@OptIn(UnstableApi::class)
class SilentHerePlayer(
    player: Player,
    private val silentHere: () -> Boolean,
    private val onPlay: () -> Boolean,
) : ForwardingSimpleBasePlayer(NotLoadingWhenStopped(player)) {

    override fun getState(): State {
        val state = super.getState()
        if (!silentHere()) return state
        return state.buildUpon().setPlaybackSuppressionReason(SILENT_HERE).build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady && onPlay()) return Futures.immediateVoidFuture()
        return super.handleSetPlayWhenReady(playWhenReady)
    }

    /** The silence started or ended: the play state the listeners know is no longer the shown one. */
    fun silenceChanged() = invalidateState()

    companion object {
        /**
         * The suppression reason that stands for "silent on this device". Media3 has none of its
         * own for it; "unsuitable audio output" is the nearest meaning (the output the user
         * listened on is gone), and no part of Media3's session or notification treats it apart
         * from any other suppression. Not SCRUBBING: Util.shouldShowPlayButton ignores that one.
         */
        const val SILENT_HERE = Player.PLAYBACK_SUPPRESSION_REASON_UNSUITABLE_AUDIO_OUTPUT
    }
}

/**
 * [player] as a SimpleBasePlayer can take it: never loading while IDLE or ENDED. The constructor of
 * SimpleBasePlayer.State throws on that pair ("isLoading only allowed when not in STATE_IDLE or
 * STATE_ENDED"), [SilentHerePlayer.getState] runs on the main thread at every event of the player,
 * and so the app was gone. ExoPlayer 1.9.0 reports the pair when an item is added to a player
 * that has ended, which PlayerViewModel does when it stages the next track (addMediaItem) after
 * the last track of the queue: one tap on Repeat there, or a queue edit (razr, 2026-12-04: 2 of 2
 * with Repeat). Such a load plays nothing until a seek or a new item, so "not loading" is also
 * the truth for whoever listens to the session. Upstream: androidx/media#2873 and #3467.
 */
@OptIn(UnstableApi::class)
private class NotLoadingWhenStopped(player: Player) : ForwardingPlayer(player) {
    override fun isLoading(): Boolean {
        val state = playbackState
        return state != Player.STATE_IDLE && state != Player.STATE_ENDED && super.isLoading()
    }
}
