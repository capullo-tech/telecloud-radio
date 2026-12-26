package tech.capullo.telecloudradio.snapcast

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.widget.Toast
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tech.capullo.audio.calibration.CalibrationState
import tech.capullo.audio.contracts.NowPlaying
import tech.capullo.audio.contracts.PlaybackController
import tech.capullo.audio.player.AudioFocusController
import tech.capullo.audio.player.DeviceSilence
import tech.capullo.audio.snapcast.ClientOnConnect
import tech.capullo.audio.snapcast.ClientOnDisconnect
import tech.capullo.audio.snapcast.ClientOnLatencyChanged
import tech.capullo.audio.snapcast.ClientOnNameChanged
import tech.capullo.audio.snapcast.ClientOnStateChanged
import tech.capullo.audio.snapcast.ClientOnVolumeChanged
import tech.capullo.audio.snapcast.Group
import tech.capullo.audio.snapcast.JoinTarget
import tech.capullo.audio.snapcast.ServerGetStatusResponse
import tech.capullo.audio.snapcast.ServerOnUpdate
import tech.capullo.audio.snapcast.ServerStatusResult
import tech.capullo.audio.snapcast.SnapcastControlClient
import tech.capullo.audio.snapcast.SnapcastRemoteArt
import tech.capullo.audio.snapcast.SnapcastStreamControl
import tech.capullo.audio.snapcast.Snapclient
import tech.capullo.audio.snapcast.Snapserver
import tech.capullo.audio.snapcast.SnapserverDiscoveryManager
import tech.capullo.audio.snapcast.SnapserverListenInfo
import tech.capullo.audio.snapcast.SnapserverNsdRegistrar
import tech.capullo.audio.snapcast.SnapserverPorts
import tech.capullo.audio.snapcast.StreamOnProperties
import tech.capullo.audio.snapcast.StreamPlayerProperties
import tech.capullo.audio.snapcast.Volume
import tech.capullo.audio.snapcast.isLocal
import tech.capullo.audio.snapcast.isLocalClientId
import tech.capullo.audio.snapcast.othersListening
import tech.capullo.telecloudradio.data.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Orchestrates the Snapcast stack.
 *
 * Broadcast (this device is the source, always on while playing):
 *   ExoPlayer tee → FIFO → snapserver → { local snapclient, LAN clients, web players }
 *
 * Listen-in (this device joins another snapserver):
 *   remote snapserver → local snapclient; metadata + transport via JSON-RPC.
 *
 * PlaybackService drives the broadcast side (it owns the ExoPlayer and the
 * foreground lifecycle); SnapcastViewModel and a scanned join URL ([join])
 * drive listen-in and the client control UI. Both observe [state].
 */
@Singleton
class SnapcastManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
) {

    data class SnapcastState(
        /** Broadcast stack running (snapserver + local snapclient live). */
        val isBroadcasting: Boolean = false,
        /** Connected snapcast clients (broadcast or listen-in, whichever is active). */
        val groups: List<Group> = emptyList(),
        /** Remote host when in listen-in mode; empty otherwise. */
        val listenHost: String = "",
        val listenPort: Int = SnapcastPorts.STREAM,
        val listenState: Snapclient.ConnectionState = Snapclient.ConnectionState.STARTING,
        /** Now-playing pushed by the remote stream while listening in. */
        val remoteProps: StreamPlayerProperties? = null,
        /** Art of the remote track: the embedded thumbnail at first, then the full image once fetched. */
        val remoteArt: ByteArray? = null,
        /** Stream id of the active group (needed for Stream.Control). */
        val streamId: String = "",
        /** Audio channel of THIS device's snapclient: stereo / left / right. */
        val snapclientChannel: String = "stereo",
        /** Broadcaster stream-control lock (blocks web/remote transport). */
        val isStreamLocked: Boolean = false,
        /** This broadcaster's resolved HTTP (web player + control) port - for the listen-in QR URL. */
        val broadcastHttpPort: Int = SnapcastPorts.HTTP,
    ) {
        val isListening: Boolean get() = listenHost.isNotEmpty()
    }

    private val _state = MutableStateFlow(SnapcastState())
    val state: StateFlow<SnapcastState> = _state.asStateFlow()

    val discovery by lazy { SnapserverDiscoveryManager(context) }

    /** This device's persistent snapclient id - marks "this device" in client lists. */
    val localClientId: String get() = Snapclient.localHostId(context)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Own snapclient volume: put back on connect, saved on every later change (spatial-role
    // memory). savedVol is read from the settings at each (re)connect; volumeRestored holds the
    // saving back until the server shows the value put back, so the server's value at connect
    // cannot be saved over it. The latency is not this phone's to keep: the broadcaster's server
    // remembers it per client, and a calibration there writes it.
    private var savedVol = 100
    private var volumeRestored = false
    private var volumeApplied = false
    private var lastPersistedVol = -1

    init {
        // Re-advertise NSD live when the user renames the server in Settings, so it takes
        // effect without restarting playback (the broadcast stack stays up for the whole
        // session). No-ops until a broadcast is running - startBroadcast reads the current
        // value itself. StateFlow replays the current value on subscribe; that first emit
        // is a no-op here because snapserverProcess is still null.
        scope.launch {
            settingsRepository.customServerName.collect { name ->
                val server = snapserver ?: return@collect
                if (!_state.value.isBroadcasting) return@collect
                val ports = server.ports
                nsdRegistrar?.stop()
                nsdRegistrar = SnapserverNsdRegistrar(context).also {
                    it.start(name, ports.streamPort, ports.tcpPort, ports.httpPort)
                }
            }
        }
        // Save own client's volume on ANY change (slider, knob, remote controller).
        scope.launch {
            _state.collect { s ->
                if (!volumeRestored) return@collect
                val localId = localClientId.takeIf { it.isNotEmpty() } ?: return@collect
                val own = s.groups.flatMap { it.clients }
                    .find { it.isLocal(localId) } ?: return@collect
                if (own.config.volume.percent != lastPersistedVol) {
                    lastPersistedVol = own.config.volume.percent
                    settingsRepository.snapclientVolume = lastPersistedVol
                }
            }
        }
    }

    // --- Broadcast side ---

    @Volatile private var snapserver: Snapserver? = null
    private var streamControl: SnapcastStreamControl? = null
    private var nsdRegistrar: SnapserverNsdRegistrar? = null

    /** Active in-process broadcast server for [tech.capullo.audio.player.SnapcastPcmSink], or null. */
    val currentServer: Snapserver? get() = snapserver

    // --- Shared (broadcast local playback / listen-in) ---

    @Volatile private var snapclient: Snapclient? = null
    private var snapclientStateJob: Job? = null
    private var controlClient: SnapcastControlClient? = null
    private var controlJob: Job? = null
    private var localChannelTagSet = false

    // --- Speaker calibration ---

    /** What this phone's broadcast plays, as PlaybackService publishes it; null while it does
     *  not broadcast. */
    @Volatile private var broadcastNowPlaying: StateFlow<NowPlaying>? = null

    /** The host name of the server this phone listens to, as that server reports it. */
    @Volatile private var listenServerName = ""

    private val calibration = SpeakerCalibration(
        context = context,
        scope = scope,
        settings = settingsRepository,
        control = { controlClient },
        groups = { _state.value.groups },
        localClientId = { localClientId },
        probes = { snapserver?.probes?.takeIf { _state.value.isBroadcasting } },
        isStreamLocked = { _state.value.isStreamLocked },
        broadcastPlays = { broadcastNowPlaying?.value?.isPlaying == true },
        // ColorOS signals a focus loss when this app's own recorder opens, which would stop the
        // local snapclient, the reference speaker, in the middle of a measurement.
        suppressFocusLosses = { audioFocus?.suppressLosses = it },
        nowPlaying = { broadcastNowPlaying?.value?.let { "${it.title} | ${it.artist}" }.orEmpty() },
        askBroadcaster = { snapclient?.askCalibration(it) },
    )

    /** The calibration the clients sheet shows: see [SpeakerCalibration.state]. */
    val calibrationState: StateFlow<CalibrationState> get() = calibration.state

    /** True while this phone listens to a broadcaster that takes calibration requests. */
    val calibrationOffered: StateFlow<Boolean> get() = calibration.offered

    /** The calibration's part of this broadcast's stream metadata: see
     *  [SpeakerCalibration.metadata]. */
    val calibrationMetadata: StateFlow<Map<String, String>> get() = calibration.metadata

    /** The calibrate button on the phone that broadcasts. RECORD_AUDIO is asked for before. */
    fun startCalibration() = calibration.start()

    /** The calibrate button on a phone that listens: asks its broadcaster for the run. */
    fun askToCalibrate() {
        val st = _state.value
        if (st.isListening) calibration.ask(listenServerName, fallbackName = st.listenHost)
    }

    /** The rig's `--es dbg calibrate`: what the calibrate button does in this phone's role. */
    fun calibrateAsButton() {
        if (_state.value.isListening) askToCalibrate() else startCalibration()
    }

    /** Forgets what the calibrations learned and sets every connected speaker's latency to 0.
     *  Says what it did in a toast, also when it refused. */
    fun startFreshCalibration() {
        val text = calibration.startFresh()
        mainHandler.post { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
    }

    // Audio focus governs THIS device's audible snapclient (not the broadcast): the snapserver keeps
    // streaming to web/LAN clients regardless, but the local snapclient is paused when another app
    // takes focus and restarted when focus returns - so two capullo apps don't mix their speaker.
    private var currentSnapclientHost: String? = null
    private var currentSnapclientPort: Int = 0
    private var currentSnapclientScheme: String = "tcp"
    private var audioFocus: AudioFocusController? = null

    // True after releaseSpeaker(): focus abandoned and the local snapclient stopped because playback
    // has been paused a while. Only an explicit Play (reclaimAudioFocus(fromPlay = true)) clears it,
    // or the earphones rule bringing the sound back (DeviceSilence.Device.comeBack).
    private var speakerReleased = false

    // --- Earphones or a Bluetooth speaker disconnect ---
    //
    // The rules are DeviceSilence (capullo-audio); this is what they do to this phone. "Silent on
    // this device" is the state releaseSpeaker() already knows: the audio focus given up and the
    // local snapclient stopped, with the broadcast untouched. It lives here and not in
    // PlaybackService because this singleton owns the focus and the local snapclient, and
    // MainActivity (the app-opened path) reaches it without binding the service. Main thread only.

    /** What the earphones rule needs of the broadcast this phone sends: PlaybackService's player. */
    interface BroadcastTransport {
        /** The broadcast plays, or is about to (a track that loads counts). */
        val playing: Boolean
        fun play()
        fun pause()
    }

    /** Set by PlaybackService while it exists. */
    var broadcastTransport: BroadcastTransport? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    // True while the rule itself pauses this phone's broadcast: that pause was not asked by
    // anybody, so a reconnect may undo it (see onBroadcastPausedByRequest).
    private var pausingForSilence = false

    private val deviceSilence = DeviceSilence(
        device = object : DeviceSilence.Device {
            override fun session(): DeviceSilence.Session {
                val st = _state.value
                val remote = st.remoteProps
                return DeviceSilence.Session(
                    playing = if (st.isListening) {
                        remote?.playbackStatus == "playing"
                    } else {
                        st.isBroadcasting && broadcastTransport?.playing == true
                    },
                    audibleHere = snapclient != null,
                    othersListen = st.groups.othersListening(localClientId),
                    // The broadcaster's lock reports canPause = false (SnapcontrolPlugin). Unknown
                    // properties count as locked: a wrong "may pause" stops the music in another
                    // room, a wrong "may not" only lets the stream run unheard here.
                    mayPause = !st.isListening || remote?.canPause == true,
                )
            }

            override fun goSilent() {
                audioFocus?.abandon()
                stopSnapclient()
            }

            override fun comeBack(askedByUser: Boolean): Boolean {
                val granted = audioFocus?.request() == true
                if (!askedByUser && !granted) return false
                speakerReleased = false
                relaunchSnapclient()
                return true
            }

            override fun pauseBroadcast() {
                if (_state.value.isListening) return sendStreamCommand("pause")
                pausingForSilence = true
                try {
                    broadcastTransport?.pause()
                } finally {
                    pausingForSilence = false
                }
            }

            override fun playBroadcast(askedByUser: Boolean): Boolean {
                if (!askedByUser && audioFocus?.request() != true) return false
                if (_state.value.isListening) sendStreamCommand("play") else broadcastTransport?.play()
                return true
            }
        },
        settings = { settingsRepository.deviceSilence },
        nowMs = SystemClock::elapsedRealtime,
        log = { Log.i(SILENCE_TAG, it) },
    )

    /** What the earphones rule holds; while silent on this device the app shows Play. */
    val silence: StateFlow<DeviceSilence.Status> = deviceSilence.status

    /** The earphones or the Bluetooth speaker of this phone are about to go away. */
    fun onOutputDisconnected() {
        calibration.onOutputChanged(disconnected = true)
        deviceSilence.onOutputDisconnected()
    }

    /** A Bluetooth or wired output connected. */
    fun onOutputConnected() {
        calibration.onOutputChanged(disconnected = false)
        deviceSilence.onOutputConnected()
    }

    /** The app came to the front (not a new configuration of the same screen). */
    fun onAppOpened() = deviceSilence.onAppOpened()

    /**
     * Play was pressed on this phone. True when the press is used up: the phone was silent after a
     * disconnect, the sound is back, and the broadcast plays already, so the caller must not pass
     * the Play on.
     */
    fun playPressedHere(): Boolean = deviceSilence.onPlayPressed()

    /** The sleep timer of a phone that listens to another phone's broadcast ended. */
    fun onSleepTimer() = deviceSilence.onSleepTimer()

    /** This phone's broadcast plays again, whoever asked. */
    fun onBroadcastPlaying() = deviceSilence.onBroadcastPlaying()

    /** Somebody paused this phone's broadcast: the app, a media button, a web player, a timer. */
    fun onBroadcastPausedByRequest() {
        if (!pausingForSilence) deviceSilence.onUserPause()
    }

    /**
     * Starts snapserver + local snapclient + stream control + NSD + control socket.
     * Idempotent - called on every "playing" transition.
     */
    fun startBroadcast(nowPlaying: StateFlow<NowPlaying>, controller: PlaybackController) {
        if (_state.value.isBroadcasting) return
        if (_state.value.isListening) return // listen-in owns the snapclient/ports
        val server = snapserver ?: Snapserver(
            context,
            STREAM_NAME,
            SnapserverPorts.free(),
        ).also { snapserver = it }
        val ports = server.ports
        Log.d(TAG, "Starting broadcast stack")
        val control = SnapcastStreamControl(nowPlaying, controller).also {
            it.isStreamLocked = _state.value.isStreamLocked
            streamControl = it
        }
        server.start(control)
        broadcastNowPlaying = nowPlaying
        calibration.onBroadcastStarted()
        startLocalSnapclient("localhost", ports.streamPort)
        nsdRegistrar = SnapserverNsdRegistrar(context)
            .also {
                it.start(
                    settingsRepository.customServerName.value,
                    ports.streamPort,
                    ports.tcpPort,
                    ports.httpPort,
                )
            }
        startControl("localhost", ports.httpPort, ownServer = true)
        _state.update { it.copy(isBroadcasting = true, broadcastHttpPort = ports.httpPort) }
    }

    fun notifyPropertiesChanged() {
        streamControl?.notifyPropertiesChanged()
    }

    /**
     * Reclaim the speaker for our local snapclient, on an explicit Play ([fromPlay]) or when the app
     * comes to the foreground. [AudioFocusController.request] unconditionally (re)acquires audio
     * focus, so a co-broadcasting app's local snapclient is evicted (its focus listener gets
     * AUDIOFOCUS_LOSS and stops); [AudioFocusController.refocus] then restarts our own snapclient if
     * a prior focus loss had stopped it. After [releaseSpeaker] only a Play takes the speaker back:
     * opening the app while paused would just hold the speaker for silence. No-op when not
     * broadcasting (audioFocus is null); the broadcast ExoPlayer/snapserver are untouched, so
     * web/LAN listeners keep streaming either way.
     */
    fun reclaimAudioFocus(fromPlay: Boolean = false) {
        val focus = audioFocus ?: return
        // Silent after a disconnect: only DeviceSilence brings the sound back (Play on this phone,
        // a reconnect, or the app opened with its setting on, which runs before this in onStart).
        // A Play of a web player, or the app coming to the front, would otherwise take the speaker
        // from whatever the user plays on this phone now, for sound out of the phone's speaker.
        if (deviceSilence.status.value.silentHere) return
        if (speakerReleased) {
            if (!fromPlay) return
            speakerReleased = false
            focus.request()
            relaunchSnapclient()
            Log.d(TAG, "speaker reclaimed on Play")
            return
        }
        focus.request()
        focus.refocus()
    }

    /** Playback actually started while the speaker was released: take it back. */
    fun retakeReleasedSpeaker() {
        if (speakerReleased) reclaimAudioFocus(fromPlay = true)
    }

    /**
     * Playback has been paused for a while: give the speaker back to the system. Abandons audio
     * focus (so no other app's playback is treated as a loss to recover from, and the quiet-watcher
     * can't resume us into silence) and stops the local snapclient. The broadcast itself keeps
     * running for other listeners. Undone by [reclaimAudioFocus] with fromPlay = true.
     */
    fun releaseSpeaker() {
        val focus = audioFocus ?: return
        if (speakerReleased || !_state.value.isBroadcasting) return
        speakerReleased = true
        focus.abandon()
        stopSnapclient()
        Log.d(TAG, "speaker released after pause")
    }

    // Written next to the served index.html (snapserver doc_root); the web
    // player fetches webcfg.json on load. Missing file → web defaults apply
    // (debug hidden, no autoplay). Toggles take effect on the page's next reload.
    fun updateWebConfig(debug: Boolean, autoplay: Boolean) {
        scope.launch {
            try {
                val dir = java.io.File(context.filesDir, "webui").apply { mkdirs() }
                java.io.File(dir, "webcfg.json").writeText("""{"debug":$debug,"autoplay":$autoplay}""")
            } catch (e: Exception) {
                Log.w(TAG, "webcfg.json write failed: ${e.message}")
            }
        }
    }

    fun stopBroadcast() {
        if (snapserver == null && streamControl == null) return
        Log.d(TAG, "Stopping broadcast stack")
        nsdRegistrar?.stop()
        nsdRegistrar = null
        streamControl?.stop()
        streamControl = null
        calibration.onBroadcastStopped()
        broadcastNowPlaying = null
        stopControl()
        stopLocalSnapclient()
        snapserver?.stop()
        snapserver = null
        localChannelTagSet = false
        _state.update {
            it.copy(isBroadcasting = false, groups = emptyList(), streamId = "", isStreamLocked = false)
        }
    }

    // --- Listen-in side ---

    /**
     * HTTP port of the snapserver we listen to, and whether it is reached through its public link
     * (`https://host`, port 443): its art (`artUrl` paths) is fetched from there.
     */
    @Volatile private var listenHttpPort = SnapcastPorts.HTTP

    @Volatile private var listenSecure = false

    /** Resolved full-size art URL of the remote track, shown or being fetched; null when none. */
    @Volatile private var remoteArtUrl: String? = null
    private var remoteArtJob: Job? = null

    /**
     * A scanned join URL's listen.json fetch, until its [connectListen]. Main thread only, like every
     * listen-in start/stop: a manual connect or a Leave during the fetch cancels it, so a slow or dead
     * broadcaster can't start a session the user has already left.
     */
    private var joinJob: Job? = null

    /**
     * Listen in on the station a scanned join URL points at ([tech.capullo.audio.snapcast.JoinUrl]).
     * On the LAN the broadcaster's `listen.json` is authoritative for its ports (see [JoinEndpoint]);
     * through the tunnel the snapclient streams over `wss`. Call on the main thread.
     */
    fun join(target: JoinTarget) {
        joinJob?.cancel()
        joinJob = scope.launch(Dispatchers.Main) {
            val listenInfo = if (target.secure) null else SnapserverListenInfo.fetch(target.host, target.httpPort)
            val endpoint = JoinEndpoint.of(target, listenInfo)
            joinJob = null
            connectListen(endpoint.host, endpoint.streamPort, endpoint.httpPort, endpoint.scheme)
        }
    }

    /**
     * [scheme] is the snapclient's: `tcp` dials the raw stream [port], `wss` a tunnel's `/stream`
     * websocket. The control plane (clients, volume, now-playing) follows it: JSON-RPC over
     * `ws://host:httpPort/jsonrpc` on the LAN, `wss://host/jsonrpc` through the tunnel.
     */
    fun connectListen(
        host: String,
        port: Int = SnapcastPorts.STREAM,
        httpPort: Int = SnapcastPorts.HTTP,
        scheme: String = "tcp",
    ) {
        Log.d(TAG, "Listen-in → $scheme://$host:$port (control :$httpPort)")
        joinJob?.cancel()
        joinJob = null
        stopBroadcast()
        stopLocalSnapclient()
        stopControl()
        clearRemoteArt()
        listenHttpPort = httpPort
        listenSecure = scheme == "wss"
        _state.update {
            it.copy(
                listenHost = host,
                listenPort = port,
                listenState = Snapclient.ConnectionState.STARTING,
                remoteProps = null,
                remoteArt = null,
                groups = emptyList(),
                streamId = "",
            )
        }
        startLocalSnapclient(host, port, scheme)
        startControl(host, httpPort, secure = scheme == "wss")
    }

    fun disconnectListen() {
        joinJob?.cancel()
        joinJob = null
        if (!_state.value.isListening) return
        Log.d(TAG, "Listen-in disconnect")
        stopLocalSnapclient()
        stopControl()
        clearRemoteArt()
        _state.update {
            it.copy(
                listenHost = "",
                remoteProps = null,
                remoteArt = null,
                groups = emptyList(),
                streamId = "",
            )
        }
    }

    // --- Client control (shared) ---

    fun adjustClientVolume(clientId: String, percent: Int, muted: Boolean) {
        // Snapcast sends a Response (not a notification) back to the sender of
        // Client.SetVolume. Apply optimistically so the local UI updates
        // immediately, same as other clients do via ClientOnVolumeChanged.
        _state.update { st ->
            st.copy(
                groups = st.groups.map { group ->
                    group.copy(
                        clients = group.clients.map { client ->
                            if (client.id == clientId) {
                                client.copy(config = client.config.copy(volume = Volume(muted, percent)))
                            } else {
                                client
                            }
                        },
                    )
                },
            )
        }
        scope.launch { controlClient?.sendSetVolume(clientId, muted, percent) }
    }

    fun adjustClientLatency(clientId: String, latencyMs: Int) {
        scope.launch { controlClient?.sendSetLatency(clientId, latencyMs) }
    }

    // Reset controls (broadcaster only). "Reset" = stereo / 100% / 0ms latency.
    private fun resetClientToDefaults(clientId: String) {
        changeClientChannel(clientId, "stereo")
        adjustClientVolume(clientId, 100, false)
        adjustClientLatency(clientId, 0)
    }

    // Reset forgets this device's saved spatial role so it sticks next launch. Only THIS device's
    // persistence is cleared - remote devices restore their own saved config on next reconnect.
    private fun clearOwnPersistence() {
        savedVol = 100
        lastPersistedVol = 100
        settingsRepository.snapclientChannel = "stereo"
        settingsRepository.snapclientVolume = 100
        _state.update { it.copy(snapclientChannel = "stereo") }
    }

    fun resetSelf() {
        clearOwnPersistence()
        val localId = localClientId.takeIf { it.isNotEmpty() } ?: return
        resetClientToDefaults(localId)
    }

    fun resetAll() {
        clearOwnPersistence()
        _state.value.groups.flatMap { it.clients }.filter { it.connected }.forEach {
            resetClientToDefaults(it.id)
        }
    }

    /** Change this device's own audio channel (stereo/left/right). */
    fun setLocalChannel(channel: String) {
        _state.update { it.copy(snapclientChannel = channel) }
        snapclient?.setChannel(channel)
        settingsRepository.snapclientChannel = channel
        val localId = localClientId.takeIf { it.isNotEmpty() } ?: return
        renameClientWithChannel(localId, channel)
    }

    /** Change any client's channel by re-tagging its name; if it's us, also
     *  switch the live audio channel. */
    fun changeClientChannel(clientId: String, channel: String) {
        renameClientWithChannel(clientId, channel)
        if (isLocalClientId(clientId, localClientId)) {
            _state.update { it.copy(snapclientChannel = channel) }
            snapclient?.setChannel(channel)
            settingsRepository.snapclientChannel = channel
        }
    }

    private fun renameClientWithChannel(clientId: String, channel: String) {
        val tag = when (channel) {
            "left" -> "[L]"
            "right" -> "[R]"
            else -> "[S]"
        }
        val client = _state.value.groups.flatMap { it.clients }
            .find { it.id == clientId || it.id.contains(clientId) || clientId.contains(it.id) }
        val base = client?.config?.name?.replace(Regex("\\s*\\[[LRS]]$"), "")?.trim()
            ?.ifBlank { client.host.name.ifBlank { client.host.ip } }
            ?: return
        val newName = "$base $tag"
        // Optimistic update so the badge refreshes immediately (sender gets a
        // Response, not an OnNameChanged echo).
        _state.update { st ->
            st.copy(
                groups = st.groups.map { group ->
                    group.copy(
                        clients = group.clients.map { c ->
                            if (c.id == clientId || c.id.contains(clientId) || clientId.contains(c.id)) {
                                c.copy(config = c.config.copy(name = newName))
                            } else {
                                c
                            }
                        },
                    )
                },
            )
        }
        scope.launch {
            controlClient?.sendSetClientName(clientId, newName)
            controlClient?.sendGetStatus()
        }
    }

    /** Broadcaster-only: toggle the stream-control lock. */
    fun toggleStreamLock() {
        val locked = !_state.value.isStreamLocked
        _state.update { it.copy(isStreamLocked = locked) }
        streamControl?.isStreamLocked = locked
    }

    /**
     * Transport control of the remote stream while listening in, asked on this phone. A Play goes
     * to the earphones rule first; a Pause is one somebody asked for.
     */
    fun sendStreamControl(command: String) {
        when (command) {
            "play" -> if (deviceSilence.onPlayPressed()) return
            "pause" -> deviceSilence.onUserPause()
        }
        sendStreamCommand(command)
    }

    private fun sendStreamCommand(command: String) {
        val streamId = _state.value.streamId.ifEmpty { return }
        scope.launch { controlClient?.sendStreamControl(streamId, command) }
    }

    // --- Internals ---

    private fun startLocalSnapclient(host: String, port: Int, scheme: String = "tcp") {
        stopSnapclient()
        speakerReleased = false
        currentSnapclientHost = host
        currentSnapclientPort = port
        currentSnapclientScheme = scheme
        localChannelTagSet = false
        // Restore this device's saved spatial role for the new connection: channel seeds the initial
        // tag; the volume is put back once the client appears (restoreOwnVolume).
        volumeRestored = false
        volumeApplied = false
        savedVol = settingsRepository.snapclientVolume
        _state.update { it.copy(snapclientChannel = settingsRepository.snapclientChannel) }
        launchSnapclient(host, port, scheme)
        // Request audio focus so the foreground app owns the speaker. On loss the local snapclient is
        // stopped (broadcast continues); on regain it's restarted with the same host/port/scheme.
        val focus = audioFocus ?: AudioFocusController(
            context,
            onPause = { stopSnapclient() },
            onResume = { relaunchSnapclient() },
        ).also { audioFocus = it }
        focus.request()
    }

    /** Starts the local snapclient again with the target of its session, if it was stopped. */
    private fun relaunchSnapclient() {
        val h = currentSnapclientHost
        if (h != null && snapclient == null) {
            launchSnapclient(h, currentSnapclientPort, currentSnapclientScheme)
        }
    }

    private fun launchSnapclient(host: String, port: Int, scheme: String) {
        val sc = Snapclient(context).also { snapclient = it }
        snapclientStateJob = scope.launch {
            sc.connectionState.collect { s -> _state.update { it.copy(listenState = s) } }
        }
        sc.start(host, port, _state.value.snapclientChannel, scheme = scheme)
    }

    private fun stopSnapclient() {
        snapclientStateJob?.cancel()
        snapclientStateJob = null
        snapclient?.stop()
        snapclient = null
    }

    // The session of the local snapclient ends (broadcast stopped, listen-in left or replaced):
    // nothing the earphones rule held is left to undo.
    private fun stopLocalSnapclient() {
        stopSnapclient()
        currentSnapclientHost = null
        speakerReleased = false
        audioFocus?.abandon()
        deviceSilence.reset()
    }

    /** [ownServer]: the connection goes to this phone's own broadcast server. */
    private fun startControl(
        host: String,
        httpPort: Int,
        secure: Boolean = false,
        ownServer: Boolean = false,
    ) {
        stopControl()
        val client = SnapcastControlClient(host, httpPort, secure).also { controlClient = it }
        controlJob = scope.launch {
            client.initialize()
            // On this phone's own server: a calibration that a process death interrupted is undone
            // once the first status is in, and no request is answered before that.
            var recoverPending = ownServer
            client.notifications.collect { notif ->
                when (notif) {
                    is ServerGetStatusResponse -> {
                        applyServer(notif.result)
                        if (ownServer) {
                            if (recoverPending) {
                                recoverPending = false
                                calibration.recoverInterrupted()
                            }
                            calibration.answerRequests(notif.result.server.groups)
                        }
                    }
                    is ServerOnUpdate -> {
                        applyServer(notif.params)
                        if (ownServer && !recoverPending) {
                            calibration.answerRequests(notif.params.server.groups)
                        }
                    }
                    is StreamOnProperties -> applyRemoteProps(notif.params.properties)
                    is ClientOnVolumeChanged -> {
                        _state.update { st ->
                            st.copy(
                                groups = st.groups.map { group ->
                                    group.copy(
                                        clients = group.clients.map { client ->
                                            if (client.id == notif.params.clientId) {
                                                client.copy(config = client.config.copy(volume = notif.params.volume))
                                            } else {
                                                client
                                            }
                                        },
                                    )
                                },
                            )
                        }
                    }
                    is ClientOnLatencyChanged -> {
                        _state.update { st ->
                            st.copy(
                                groups = st.groups.map { group ->
                                    group.copy(
                                        clients = group.clients.map { client ->
                                            if (client.id == notif.params.clientId) {
                                                client.copy(config = client.config.copy(latency = notif.params.latency))
                                            } else {
                                                client
                                            }
                                        },
                                    )
                                },
                            )
                        }
                    }
                    // What a phone reports about itself (its media volume, its output, a
                    // calibration it asks for): the run gives no turn to one at volume 0, the
                    // clients sheet shows the output, and a request is answered.
                    is ClientOnStateChanged -> {
                        _state.update { st ->
                            st.copy(
                                groups = st.groups.map { group ->
                                    group.copy(
                                        clients = group.clients.map { client ->
                                            if (client.id == notif.params.clientId) {
                                                client.copy(state = notif.params.state)
                                            } else {
                                                client
                                            }
                                        },
                                    )
                                },
                            )
                        }
                        if (ownServer && !recoverPending) {
                            calibration.answerRequests(_state.value.groups)
                        }
                    }
                    is ClientOnConnect -> {
                        // It may play through another output now: what the calibrations learned
                        // about it no longer holds.
                        if (ownServer) calibration.onClientConnected(notif.params.id)
                        controlClient?.sendGetStatus()
                    }
                    is ClientOnDisconnect,
                    is ClientOnNameChanged,
                    -> {
                        controlClient?.sendGetStatus()
                    }
                    else -> {}
                }
            }
        }
    }

    private fun stopControl() {
        controlJob?.cancel()
        controlJob = null
        runCatching { controlClient?.close() }
        controlClient = null
        calibration.onControlStopped()
    }

    private suspend fun applyServer(result: ServerStatusResult) {
        val groups = result.server.groups
        _state.update {
            it.copy(
                groups = groups,
                streamId = groups.firstOrNull()?.streamId ?: it.streamId,
            )
        }
        mergeGroupsIfNeeded(groups)
        maybeSetInitialChannelTag(groups)
        syncLocalChannelFromName(groups)
        restoreOwnVolume(groups)
        // Read the active stream's properties on connect so listen-in now-playing
        // shows immediately instead of waiting for the next OnProperties push
        if (_state.value.isListening) {
            listenServerName = result.server.server.host.name
            val activeStreamId = groups.firstOrNull()?.streamId
            result.server.streams.find { it.id == activeStreamId }?.properties?.let { sp ->
                applyRemoteProps(
                    StreamPlayerProperties(
                        playbackStatus = sp.playbackStatus ?: "",
                        canPlay = sp.canPlay,
                        canPause = sp.canPause,
                        canGoNext = sp.canGoNext,
                        canGoPrevious = sp.canGoPrevious,
                        canControl = sp.canControl,
                        metadata = sp.metadata,
                    ),
                )
            }
        }
    }

    private fun applyRemoteProps(props: StreamPlayerProperties) {
        // Before anything below returns: the calibration's volume lease and the broadcaster's
        // word on requests ride the same metadata.
        calibration.onStreamMetadata(props.metadata, listening = _state.value.isListening)
        // The stream this phone listens to plays again, whoever asked: a pause of the earphones
        // rule is over. This runs on the control client's thread; the rule runs on the main one.
        if (_state.value.isListening && props.playbackStatus == "playing") {
            mainHandler.post { deviceSilence.onBroadcastPlaying() }
        }
        val meta = props.metadata
        if (meta == null) {
            // Keep previous art when a play/pause-only event carries no metadata
            _state.update { it.copy(remoteProps = props) }
            return
        }
        val st = _state.value
        // Only a listener fetches: while broadcasting these are our own properties echoed back.
        val url = if (st.isListening) SnapcastRemoteArt.resolveUrl(meta.artUrl, st.listenHost, listenHttpPort, listenSecure) else null
        if (url != null && url == remoteArtUrl) {
            // Same picture (every transport flip re-sends the metadata): keep what is shown or coming.
            _state.update { it.copy(remoteProps = props) }
            return
        }
        remoteArtJob?.cancel()
        remoteArtUrl = url
        // The embedded thumbnail shows at once; the full image replaces it when the download lands.
        val thumb = meta.artData?.let { ad -> runCatching { Base64.decode(ad.data, Base64.DEFAULT) }.getOrNull() }
        _state.update { it.copy(remoteProps = props, remoteArt = thumb) }
        if (url == null) return
        remoteArtJob = scope.launch {
            val full = SnapcastRemoteArt.download(url) ?: return@launch
            // Checked inside the update so a newer track's art, set concurrently, is never overwritten.
            _state.update { if (remoteArtUrl == url) it.copy(remoteArt = full) else it }
        }
    }

    private fun clearRemoteArt() {
        remoteArtJob?.cancel()
        remoteArtJob = null
        remoteArtUrl = null
    }

    // Give this device's local snapclient an initial channel tag ([S]/[L]/[R])
    // once it appears in the group, so the control sheet shows a channel badge
    // and can cycle it. Runs once per (re)connect.
    private fun maybeSetInitialChannelTag(groups: List<Group>) {
        if (localChannelTagSet) return
        val localId = localClientId.takeIf { it.isNotEmpty() } ?: return
        val client = groups.flatMap { it.clients }
            .find { it.isLocal(localId) } ?: return
        localChannelTagSet = true
        if (Regex("\\s*\\[[LRS]]$").containsMatchIn(client.config.name)) return // already tagged
        val tag = when (_state.value.snapclientChannel) {
            "left" -> "[L]"
            "right" -> "[R]"
            else -> "[S]"
        }
        val base = client.config.name.ifBlank { client.host.name.ifBlank { client.host.ip } }
        scope.launch {
            controlClient?.sendSetClientName(client.id, "$base $tag")
            controlClient?.sendGetStatus()
        }
    }

    // Adopt a channel change made from another controller (web/app) to our own
    // client - keeps the live audio channel in step with the [L/R/S] name tag.
    private fun syncLocalChannelFromName(groups: List<Group>) {
        val localId = localClientId.takeIf { it.isNotEmpty() } ?: return
        val client = groups.flatMap { it.clients }
            .find { it.isLocal(localId) } ?: return
        val tag = Regex("\\s*\\[([LRS])]$").find(client.config.name)?.groupValues?.get(1) ?: return
        val newChannel = when (tag) {
            "L" -> "left"
            "R" -> "right"
            else -> "stereo"
        }
        if (newChannel != _state.value.snapclientChannel) {
            _state.update { it.copy(snapclientChannel = newChannel) }
            snapclient?.setChannel(newChannel)
            settingsRepository.snapclientChannel = newChannel
        }
    }

    // Put this device's saved volume on its own snapclient on connect; the init collector saves
    // every later change. Done (volumeRestored) only once the server shows the saved value, so
    // the server's value at connect cannot be saved over it.
    private fun restoreOwnVolume(groups: List<Group>) {
        if (volumeRestored) return
        val localId = localClientId.takeIf { it.isNotEmpty() } ?: return
        val own = groups.flatMap { it.clients }
            .find { it.isLocal(localId) } ?: return
        val vol = own.config.volume.percent
        if (vol == savedVol) {
            volumeRestored = true
            lastPersistedVol = vol
        } else if (!volumeApplied) {
            volumeApplied = true
            scope.launch {
                controlClient?.sendSetVolume(own.id, own.config.volume.muted, savedVol)
                controlClient?.sendGetStatus()
            }
        }
    }

    private fun mergeGroupsIfNeeded(groups: List<Group>) {
        // Do NOT delete disconnected clients: web players briefly disconnect when
        // backgrounded, then reconnect with the same id - deleting wipes their
        // stored name and latency calibration. Merge ONLY when CONNECTED clients
        // are split across multiple groups; groups holding only disconnected
        // clients are ignored (avoids a SetClients/OnUpdate storm).
        val groupsWithConnected = groups.filter { g -> g.clients.any { it.connected } }
        if (groupsWithConnected.size <= 1) return
        val targetGroupId = groupsWithConnected.first().id
        val connectedIds = groups.flatMap { it.clients }.filter { it.connected }.map { it.id }
        scope.launch { controlClient?.sendGroupSetClients(targetGroupId, connectedIds) }
        Log.d(TAG, "Merging ${groupsWithConnected.size} groups → $targetGroupId (${connectedIds.size} clients)")
    }

    companion object {
        private const val TAG = "SnapcastManager"

        /** The earphones rule's decisions, one info line each (also DeviceSilence's own). */
        private const val SILENCE_TAG = "DeviceSilence"

        /** The Snapcast stream `name=` identity for this app (web player + snapclients). */
        private const val STREAM_NAME = "TelecloudRadio"
    }
}
