package tech.capullo.telecloudradio.player

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.app.ServiceCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaNotification
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import tech.capullo.telecloudradio.snapcast.SnapcastManager
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps the microphone open to this app while it broadcasts off screen, for the speaker
 * calibration: a run that a listening phone asks for usually reaches a broadcaster whose screen
 * is off, and a run started at the button outlasts the screen timeout.
 *
 * Android 11+ silences the microphone of an app that is off screen unless one of its foreground
 * services has the type `microphone`, and gives that type only to a service put in the foreground
 * while the app is on screen. PlaybackService cannot carry it: Media3 puts that service in the
 * foreground itself, with `mediaPlayback` alone, at every notification update (Media3 1.9.0,
 * MediaNotificationManager.startForeground). So [MicHoldService] carries it, next to
 * PlaybackService and under the same notification.
 *
 * Held from the first moment all of these hold with the app on screen, until one of them ends:
 * this phone broadcasts, PlaybackService is in the foreground ([mediaNotification]), and
 * RECORD_AUDIO is granted. Given up off screen (PlaybackService left the foreground after a long
 * pause), it comes back the next time the app is on screen. Main thread only.
 */
@OptIn(UnstableApi::class)
@Singleton
class MicHold @Inject constructor(
    @ApplicationContext private val context: Context,
    snapcastManager: SnapcastManager,
) {
    /** PlaybackService's notification while that service is in the foreground, else null. The
     *  hold shows it as its own, so the user sees one notification. Set by PlaybackService. */
    var mediaNotification: MediaNotification? = null
        set(value) {
            field = value
            sync()
        }

    /** MainActivity is on screen. Set by MainActivity. */
    var appOnScreen = false
        set(value) {
            field = value
            sync()
        }

    private var broadcasting = false

    /** The service that holds the microphone now; null while none does. */
    private var service: MicHoldService? = null

    /** The service was asked for and has not said yet how it went. */
    private var requested = false

    init {
        CoroutineScope(Dispatchers.Main.immediate).launch {
            snapcastManager.state.map { it.isBroadcasting }.distinctUntilChanged().collect {
                broadcasting = it
                sync()
            }
        }
    }

    /** Takes the hold when it is wanted and the app is on screen, gives it up when it is not
     *  wanted any more. Also for the caller that knows RECORD_AUDIO was just granted. */
    fun sync() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val wanted = broadcasting && mediaNotification != null && granted
        if (!wanted) {
            service?.giveUp()
            return
        }
        if (appOnScreen && service == null && !requested) {
            requested = true
            context.startService(Intent(context, MicHoldService::class.java))
        }
    }

    /** [MicHoldService] says how its start went: itself when it holds, null when it does not. */
    internal fun onStarted(holding: MicHoldService?) {
        requested = false
        service = holding
    }

    /** [stopped] holds nothing any more. */
    internal fun onStopped(stopped: MicHoldService) {
        if (service === stopped) service = null
    }
}

/** The foreground service of type `microphone` behind [MicHold]. It does nothing else. */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class MicHoldService : Service() {

    @Inject lateinit var micHold: MicHold

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val shared = micHold.mediaNotification
        val holds = shared != null && try {
            ServiceCompat.startForeground(
                this,
                shared.notificationId,
                shared.notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
            true
        } catch (e: SecurityException) {
            // Android 14+ throws for a microphone service that is not started from the screen.
            Log.i(TAG, "microphone not held: ${e.message}")
            false
        } catch (e: IllegalStateException) {
            // Android 12+: no foreground service start from the background.
            Log.i(TAG, "microphone not held: ${e.message}")
            false
        }
        if (holds) {
            Log.i(TAG, "microphone held while this phone broadcasts")
            micHold.onStarted(this)
        } else {
            micHold.onStarted(null)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /**
     * Leaves the foreground and stops. The notification is detached first: it is PlaybackService's,
     * and Android removes the notification of a service that stops while no other foreground
     * service shows the same one.
     */
    fun giveUp() {
        Log.i(TAG, "microphone given up")
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
        micHold.onStopped(this)
        stopSelf()
    }

    override fun onDestroy() {
        micHold.onStopped(this)
        super.onDestroy()
    }

    private companion object {
        const val TAG = "MicHold"
    }
}
