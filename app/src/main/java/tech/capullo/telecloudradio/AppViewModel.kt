package tech.capullo.telecloudradio

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import tech.capullo.telecloudradio.data.SettingsRepository
import tech.capullo.telecloudradio.data.playlist.ActiveTrackRepository
import tech.capullo.telecloudradio.data.playlist.PlaybackCommand
import tech.capullo.telecloudradio.player.PlaybackService
import tech.capullo.telecloudradio.snapcast.SnapcastManager
import javax.inject.Inject
import kotlin.coroutines.resume

@HiltViewModel
class AppViewModel @Inject constructor(
    private val activeTrackRepository: ActiveTrackRepository,
    private val settings: SettingsRepository,
    private val snapcastManager: SnapcastManager,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    val activePlayback = activeTrackRepository.activePlayback

    /** What the earphones rule holds on this phone; while silent here the mini player shows Play. */
    val silence = snapcastManager.silence

    /** The activity is being built again for a new configuration; nobody opened the app then. */
    var restartingForConfiguration = false

    private var controller: MediaController? = null

    init {
        viewModelScope.launch {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            controller = suspendCancellableCoroutine { cont ->
                // The app's own controller: see PlaybackService.playPressedOutsideApp.
                val future = MediaController.Builder(context, token)
                    .setConnectionHints(Bundle().apply { putBoolean(PlaybackService.IN_APP_CONTROLLER, true) })
                    .buildAsync()
                future.addListener({
                    runCatching { cont.resume(future.get()) }
                }, ContextCompat.getMainExecutor(context))
                cont.invokeOnCancellation { future.cancel(true) }
            }
        }
    }

    /** Returns (chatId, chatTitle) to auto-open if the user has the setting on. */
    fun getAutoOpenDestination(): Pair<Long, String>? {
        if (!settings.rememberLastGroup) return null
        val id = settings.lastGroupId
        val title = settings.lastGroupTitle
        return if (id != -1L && title.isNotBlank()) Pair(id, title) else null
    }

    fun saveLastGroup(chatId: Long, chatTitle: String) {
        settings.lastGroupId = chatId
        settings.lastGroupTitle = chatTitle
    }

    fun playPause() {
        val ctrl = controller ?: return
        if (ctrl.isPlaying) return ctrl.pause()
        // Play on this phone: on a phone that is silent after its earphones disconnected the press
        // brings the sound back, and the broadcast plays already for the others.
        if (!snapcastManager.playPressedHere()) ctrl.play()
    }

    fun next() {
        activeTrackRepository.emitCommand(PlaybackCommand.NEXT)
    }
    fun prev() {
        activeTrackRepository.emitCommand(PlaybackCommand.PREV)
    }

    override fun onCleared() {
        controller?.release()
        super.onCleared()
    }
}
