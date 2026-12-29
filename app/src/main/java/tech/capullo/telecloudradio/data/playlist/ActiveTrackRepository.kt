package tech.capullo.telecloudradio.data.playlist

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import tech.capullo.telecloudradio.data.TrackKey
import tech.capullo.telecloudradio.data.db.MediaMessageEntity
import javax.inject.Inject
import javax.inject.Singleton

enum class PlaybackCommand { NEXT, PREV }

data class ActivePlayback(
    val track: MediaMessageEntity,
    val chatId: Long,
    val chatTitle: String,
    val albumArt: ByteArray? = null,
    val isPlaying: Boolean = false,
)

@Singleton
class ActiveTrackRepository @Inject constructor() {
    private val _activePlayback = MutableStateFlow<ActivePlayback?>(null)
    val activePlayback: StateFlow<ActivePlayback?> = _activePlayback.asStateFlow()

    private val _command = MutableSharedFlow<PlaybackCommand>(extraBufferCapacity = 1)
    val command: SharedFlow<PlaybackCommand> = _command.asSharedFlow()

    // One-off user-facing notices raised from non-UI layers (e.g. PlaybackService's silence
    // watchdog skipping a track that decodes to silence). PlayerViewModel forwards these to the
    // player screen's snackbar.
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    // PlaybackService's crossfade handing the broadcast over to the track PlayerViewModel staged
    // next. The handoff swaps the session's player, which reaches the MediaController as a
    // transition with no reason of its own, so PlayerViewModel takes this as the signal and syncs
    // as for a gapless advance once its controller shows that track.
    private val _crossfadeHandoffs = MutableSharedFlow<TrackKey>(extraBufferCapacity = 1)
    val crossfadeHandoffs: SharedFlow<TrackKey> = _crossfadeHandoffs.asSharedFlow()

    // A track PlaybackService's player could not read. Not a NEXT: the track can be the one
    // staged behind the playing one (its load failed ahead of time), and a NEXT from the track
    // that just ended would start it again. PlayerViewModel goes on with the track after it.
    private val _failedTracks = MutableSharedFlow<TrackKey>(extraBufferCapacity = 1)
    val failedTracks: SharedFlow<TrackKey> = _failedTracks.asSharedFlow()

    fun set(track: MediaMessageEntity, chatId: Long, chatTitle: String) {
        _activePlayback.value = ActivePlayback(track, chatId, chatTitle)
    }

    fun updateAlbumArt(albumArt: ByteArray?) {
        _activePlayback.value = _activePlayback.value?.copy(albumArt = albumArt)
    }

    // Replace the track with the tag-resolved one (title/artist read from the file after
    // download) so the snapcast/web now-playing shows the real title/artist, not the filename.
    fun updateTrack(track: MediaMessageEntity) {
        _activePlayback.value = _activePlayback.value?.copy(track = track)
    }

    fun updateIsPlaying(isPlaying: Boolean) {
        _activePlayback.value = _activePlayback.value?.copy(isPlaying = isPlaying)
    }

    fun emitCommand(cmd: PlaybackCommand) {
        _command.tryEmit(cmd)
    }

    fun emitMessage(message: String) {
        _messages.tryEmit(message)
    }

    fun emitCrossfadeHandoff(target: TrackKey) {
        _crossfadeHandoffs.tryEmit(target)
    }

    fun emitTrackFailed(track: TrackKey) {
        _failedTracks.tryEmit(track)
    }

    fun clear() {
        _activePlayback.value = null
    }
}
