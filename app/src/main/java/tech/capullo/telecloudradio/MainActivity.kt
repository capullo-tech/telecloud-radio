package tech.capullo.telecloudradio

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import tech.capullo.audio.calibration.FileCalibrationLog
import tech.capullo.audio.snapcast.JoinUrl
import tech.capullo.audio.tunnel.TunnelManager
import tech.capullo.telecloudradio.data.SettingsRepository
import tech.capullo.telecloudradio.data.ThemeMode
import tech.capullo.telecloudradio.data.playlist.ActiveTrackRepository
import tech.capullo.telecloudradio.data.playlist.PlayerStateStore
import tech.capullo.telecloudradio.player.MicHold
import tech.capullo.telecloudradio.player.PlaybackService
import tech.capullo.telecloudradio.snapcast.SnapcastManager
import tech.capullo.telecloudradio.ui.player.PlayerViewModel
import tech.capullo.telecloudradio.ui.settings.StoreResetDialog
import tech.capullo.telecloudradio.ui.theme.TelecloudRadioTheme
import java.io.IOException
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var settings: SettingsRepository

    @Inject lateinit var playerState: PlayerStateStore

    @Inject lateinit var snapcastManager: SnapcastManager

    @Inject lateinit var tunnelManager: TunnelManager

    @Inject lateinit var micHold: MicHold

    // Read only to feed the album-art tint into the theme; playback itself is driven by
    // PlayerViewModel, which owns this repository's writes.
    @Inject lateinit var activeTrackRepository: ActiveTrackRepository

    // Activity-scoped, the same instances AppNavHost and PlayerScreen get (both use this activity's
    // ViewModelStore), so they survive a configuration change and the dbg hooks drive the real ones.
    private val appViewModel: AppViewModel by viewModels()
    private val playerViewModel: PlayerViewModel by viewModels()

    // ADB test hooks, mirroring QuantumCast's. MainActivity is the exported launcher, so these are
    // gated to debuggable builds - a release build must expose no control surface to other apps.
    // That guard used to make hooks pointless here, because the rig could only run release-signed
    // TC (a debug build changes the signature, which forces an uninstall and wipes the Telegram
    // session). The `rig` build type removes that: debuggable AND release-signed. Build it with
    // :app:assembleRig, or this is dead code.
    //
    // The other side of that guard: on a rig build there is no caller check at all. MainActivity is
    // exported and singleTop, so EVERY app on the device can fire these hooks - `dbg tunnel` from
    // any installed app opens a public trycloudflare.com URL onto the snapserver port. That is
    // acceptable only because rig builds stay on the bench. Never hand one to a user.
    //
    // The activity must ALREADY be running - a cold start does not reach onNewIntent.
    //   adb shell am start -n tech.capullo.telecloudradio/.MainActivity --es dbg tunnel --ez on true
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Activity hygiene: runs on release builds too, so that a later getIntent() sees the intent
        // actually being handled.
        setIntent(intent)
        handleJoin(intent)
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val hook = intent.getStringExtra("dbg") ?: return
        // A typo in a hook name, or in a flag name, is otherwise silent: you send the command and
        // watch the phone do nothing. The extra keys are logged too, because `--ez On true` is the
        // same class of mistake and just as invisible. `adb logcat -s MainActivity` answers both.
        // joinToString, not the raw keySet: a Bundle's key set has no useful toString() and prints
        // as MapCollections$KeySet@183a9, which defeats the point.
        Log.i(TAG, "dbg hook: $hook, extras=${intent.extras?.keySet()?.joinToString()}")
        when (hook) {
            // Ask for the public-link tunnel without the taps to the QR dialog's Cloudflare chip.
            // PlaybackService collects tunnelManager.requested, so writing it here drives the real
            // wiring - the same path the chip uses, not a shortcut around it.
            // `on` defaults to true, matching QuantumCast's identical hook and QC's convention for
            // dbg boolean extras (pcmdump's `probe` too): the default is the thing you usually
            // want, since turning the tunnel ON is what the hook exists for. Defaulting to false
            // was considered and rejected - it only guards against a mistyped command on a build
            // that is debuggable by definition, and it would make a bare `--es dbg tunnel` mean
            // opposite things on two apps that share a rig phone.
            "tunnel" -> tunnelManager.setRequested(intent.getBooleanExtra("on", true))
            // Lock or unlock the stream of this broadcast, as the lock in the clients sheet.
            // am start ... --es dbg lock
            "lock" -> snapcastManager.toggleStreamLock()
            // Start (or stop) the sleep timer with a length in seconds; the Settings allow no less
            // than 5 minutes. am start ... --es dbg sleep --ei seconds 20
            "sleep" -> playerViewModel.toggleSleepTimer(intent.getIntExtra("seconds", DBG_SLEEP_SECONDS))
            // The earphones rule without earphones: what OutputWatcher reports when an output goes
            // away (on=false) or connects (on=true). am start ... --es dbg earphones --ez on false
            "earphones" ->
                if (intent.getBooleanExtra("on", true)) {
                    snapcastManager.onOutputConnected()
                } else {
                    snapcastManager.onOutputDisconnected()
                }
            // What the calibrate button of the clients sheet does in this phone's role: the run on
            // the phone that broadcasts, the request on a phone that listens. It asks for no
            // permission: a broadcaster without RECORD_AUDIO refuses.
            // am start ... --es dbg calibrate
            "calibrate" -> {
                micHold.sync()
                snapcastManager.calibrateAsButton()
            }
            // Forget what the calibrations learned, every speaker's latency to 0.
            // am start ... --es dbg startfresh
            "startfresh" -> snapcastManager.startFreshCalibration()
            // Copy the calibration log to /sdcard/Android/data/<pkg>/files/, where adb can read
            // it. It holds every line the calibration logged, the measurements too, and it is
            // still there when logcat has turned over or the system has killed the app. It needs
            // no broadcast. am start ... --es dbg callog ; adb logcat -s TcCalLog
            "callog" -> lifecycleScope.launch(Dispatchers.IO) { exportCalibrationLog() }
            else -> Log.w(TAG, "unknown dbg hook: $hook")
        }
    }

    private fun exportCalibrationLog() {
        val tag = "TcCalLog"
        val dir = getExternalFilesDir(null)
        if (dir == null) {
            Log.w(tag, "no external files dir")
            return
        }
        try {
            val copies = FileCalibrationLog(this).exportTo(dir)
            if (copies.isEmpty()) Log.i(tag, "no calibration has logged a line yet")
            copies.forEach { Log.i(tag, "${it.absolutePath} ${it.length()} bytes") }
        } catch (e: IOException) {
            Log.w(tag, "copy failed", e)
        }
    }

    /**
     * The host of the station a join URL just joined, until AppNavHost has shown its listen-in screen.
     */
    private var joinHost by mutableStateOf<String?>(null)

    /**
     * Join-by-QR: a capullo "listen" QR encodes a join URL (JoinUrl), which reaches us through the
     * manifest's VIEW filters, either straight from a camera scan or from the landing page's "Open in
     * Telecloud Radio" intent link. Anything else is not ours and is ignored.
     */
    private fun handleJoin(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        val target = JoinUrl.parse(intent.dataString ?: return) ?: return
        Log.i(TAG, "join: $target")
        snapcastManager.join(target)
        joinHost = target.host
    }

    // "The app is opened" for a phone that is silent after its earphones disconnected: the sound
    // comes back when the setting says so (DeviceSilence). An activity that is only built again for
    // a new configuration (rotation, dark mode, font size) was not opened by anybody.
    //
    // Then the speaker is reclaimed for our local snapclient: reclaimAudioFocus() does
    // request()+refocus(), evicting whatever else holds audio focus (another app, or a
    // co-broadcasting QuantumCast on this device) and restarting our snapclient if a prior focus
    // loss had stopped it. No-op when not broadcasting (audioFocus is null) and idempotent when we
    // already hold focus, so cold launch / rotation are harmless. Without this, the broadcast
    // ExoPlayer stays isPlaying=true forever, so onIsPlayingChanged fires only on the first play - a
    // plain app-switch back to TC never reclaimed. Deliberately more eager than a normal media app
    // (which grabs the speaker only on explicit play, never on mere foreground): the point is "I
    // switched to TC, take over". Not while the phone is still silent after a disconnect (the
    // "Resume when the app is opened" setting off): reclaimAudioFocus leaves that to the earphones
    // rule, so opening the app does not take the speaker for sound out of the phone's speaker.
    // FUTURE (on/off setting): the only case where always-stealing could annoy is QC + TC
    // BOTH broadcasting on one device and you foreground TC just to glance - it silences QC
    // here (QC keeps broadcasting to other rooms). If that ever bites, gate this call behind a
    // SettingsRepository "reclaim speaker when opened" toggle (default on), mirroring
    // favoriteStationIds/balance/themeMode: if (settings.reclaimOnForeground.value) reclaim...().
    override fun onStart() {
        super.onStart()
        if (!appViewModel.restartingForConfiguration) snapcastManager.onAppOpened()
        appViewModel.restartingForConfiguration = false
        snapcastManager.reclaimAudioFocus()
    }

    // On screen: the microphone can be taken for a calibration that runs while this phone is off
    // screen later (MicHold).
    override fun onResume() {
        super.onResume()
        micHold.appOnScreen = true
    }

    override fun onStop() {
        micHold.appOnScreen = false
        appViewModel.restartingForConfiguration = isChangingConfigurations
        super.onStop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val themeMode by settings.themeMode.collectAsStateWithLifecycle()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }
            // Drive system-bar icon appearance off the in-app theme, not the OS night mode:
            // enableEdgeToEdge()'s default detectDarkMode reads Configuration.uiMode, so forcing the
            // app dark while the phone is in light mode left dark-on-dark (invisible) status icons.
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        Color.TRANSPARENT,
                        Color.TRANSPARENT,
                    ) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(
                        lightScrim,
                        darkScrim,
                    ) { darkTheme },
                )
                onDispose {}
            }
            val artTheme by settings.artTheme.collectAsStateWithLifecycle()
            val activePlayback by activeTrackRepository.activePlayback.collectAsStateWithLifecycle()
            TelecloudRadioTheme(
                darkTheme = darkTheme,
                albumArt = activePlayback?.albumArt.takeIf { artTheme },
            ) {
                AppNavHost(joinHost = joinHost, onJoinShown = { joinHost = null })
                StoreResetDialog(settings, playerState)
            }
        }
        // A recreated activity (savedInstanceState) or a relaunch from Recents carries the intent that
        // started it: re-handling that would rejoin a station the user may have left long ago.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            handleJoin(intent)
        }
    }

    private companion object {
        private const val TAG = "MainActivity"

        // Length of the `dbg sleep` timer when the hook names none: long enough to send the hook
        // and look at the phone, short enough to wait for. A bench convenience, not a measurement.
        private const val DBG_SLEEP_SECONDS = 20

        // Scrims matching the framework defaults enableEdgeToEdge() uses for the 3-button nav bar.
        private val lightScrim = Color.argb(0xe6, 0xff, 0xff, 0xff)
        private val darkScrim = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
