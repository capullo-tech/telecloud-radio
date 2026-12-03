package tech.capullo.telecloudradio.snapcast

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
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
import tech.capullo.audio.contracts.NowPlaying
import tech.capullo.audio.contracts.PlaybackController
import tech.capullo.audio.player.AudioFocusController
import tech.capullo.audio.player.DeviceSilence
import tech.capullo.audio.snapcast.ClientOnConnect
import tech.capullo.audio.snapcast.ClientOnDisconnect
import tech.capullo.audio.snapcast.ClientOnLatencyChanged
import tech.capullo.audio.snapcast.ClientOnNameChanged
import tech.capullo.audio.snapcast.ClientOnVolumeChanged
import tech.capullo.audio.snapcast.Group
import tech.capullo.audio.snapcast.JoinTarget
import tech.capullo.audio.snapcast.ServerGetStatusResponse
import tech.capullo.audio.snapcast.ServerOnUpdate
import tech.capullo.audio.snapcast.ServerStatusResult
import tech.capullo.audio.snapcast.SnapcastControlClient
import tech.capullo.audio.snapcast.SnapcastRemoteArt
import tech.capullo.audio.snapcast.SnapclientProcess
import tech.capullo.audio.snapcast.SnapcontrolPlugin
import tech.capullo.audio.snapcast.SnapserverDiscoveryManager
import tech.capullo.audio.snapcast.SnapserverListenInfo
import tech.capullo.audio.snapcast.SnapserverNsdRegistrar
import tech.capullo.audio.snapcast.SnapserverPorts
import tech.capullo.audio.snapcast.SnapserverProcess
import tech.capullo.audio.snapcast.StreamOnProperties
import tech.capullo.audio.snapcast.StreamPlayerProperties
import tech.capullo.audio.snapcast.Volume
import tech.capullo.audio.snapcast.othersListening
import tech.capullo.audio.snapcast.withoutReferenceTaps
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
        val listenState: SnapclientProcess.ConnectionState = SnapclientProcess.ConnectionState.STARTING,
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
    val localClientId: String get() = SnapclientProcess.localHostId(context)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Own snapclient vol/latency restore + persist (spatial-role memory). savedVol/savedLat are
    // refreshed from settings at each (re)connect; volLatRestored gates persistence until the server
    // reflects the restored values, so the connect-time default can't be persisted over saved.
    private var savedVol = 100
    private var savedLat = 0
    private var volLatRestored = false
    private var volLatApplied = false
    private var lastPersistedVol = -1
    private var lastPersistedLat = Int.MIN_VALUE

    init {
        // Re-advertise NSD live when the user renames the server in Settings, so it takes
        // effect without restarting playback (the broadcast stack stays up for the whole
        // session). No-ops until a broadcast is running - startBroadcast reads the current
        // value itself. StateFlow replays the current value on subscribe; that first emit
        // is a no-op here because snapserverProcess is still null.
        scope.launch {
            settingsRepository.customServerName.collect { name ->
                val snapserver = snapserverProcess ?: return@collect
                if (!_state.value.isBroadcasting) return@collect
                val ports = snapserver.ports
                nsdRegistrar?.stop()
                nsdRegistrar = SnapserverNsdRegistrar(context).also {
                    it.start(name, ports.streamPort, ports.tcpPort, ports.httpPort)
                }
            }
        }
        // Persist own client's volume/latency on ANY change (slider, knob, remote controller).
        scope.launch {
            _state.collect { s ->
                if (!volLatRestored) return@collect
                val localId = localClientId.takeIf { it.isNotEmpty() } ?: return@collect
                val own = s.groups.flatMap { it.clients }
                    .find { it.id == localId || it.id.contains(localId) } ?: return@collect
                if (own.config.volume.percent != lastPersistedVol || own.config.latency != lastPersistedLat) {
                    lastPersistedVol = own.config.volume.percent
                    lastPersistedLat = own.config.latency
                    settingsRepository.snapclientVolume = lastPersistedVol
                    settingsRepository.snapclientLatency = lastPersistedLat
                }
            }
        }
    }

    // --- Broadcast side ---

    private var snapserverProcess: SnapserverProcess? = null
    private var snapcontrolPlugin: SnapcontrolPlugin? = null
    private var nsdRegistrar: SnapserverNsdRegistrar? = null
    private var snapserverJob: Job? = null

    // --- Shared (broadcast local playback / listen-in) ---

    @Volatile private var snapclientProcess: SnapclientProcess? = null
    private var snapclientJob: Job? = null
    private var snapclientStateJob: Job? = null
    private var controlClient: SnapcastControlClient? = null
    private var controlJob: Job? = null
    private var localChannelTagSet = false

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
                    audibleHere = snapclientProcess != null,
                    othersListen = st.groups.othersListening(localClientId),
                    // The broadcaster's lock reports canPause = false (SnapcontrolPlugin). Unknown
                    // properties count as locked: a wrong "may pause" stops the music in another
                    // room, a wrong "may not" only lets the stream run unheard here.
                    mayPause = !st.isListening || remote?.canPause == true,
                )
            }

            override fun goSilent() {
                audioFocus?.abandon()
                destroySnapclientProcess()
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
    fun onOutputDisconnected() = deviceSilence.onOutputDisconnected()

    /** A Bluetooth or wired output connected. */
    fun onOutputConnected() = deviceSilence.onOutputConnected()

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

    // --- Calibration support ---
    //
    // CalibrationHost (capullo-audio) needs three things this class already owns privately: the
    // JSON-RPC control client to write latencies, and the focus controller so a mic capture does
    // not stop the local snapclient mid-run. (`localClientId` is already public, above.) Exposed
    // narrowly and read-only rather than making the fields public - the manager stays the owner of
    // both lifecycles.

    /** JSON-RPC control, or null when neither broadcasting nor listening in. */
    val calibrationControl: SnapcastControlClient? get() = controlClient

    /**
     * Suppress audio-focus LOSS handling for the duration of a mic capture.
     *
     * Opening this app's own recorder makes some OEM builds signal a focus loss, which would stop
     * the local snapclient - the reference speaker - in the middle of a measurement.
     */
    fun suppressFocusLosses(suppress: Boolean) {
        audioFocus?.suppressLosses = suppress
    }

    /** Re-request server state, so a calibration reads back the latency it just wrote. */
    fun refreshStatus() {
        scope.launch { controlClient?.sendGetStatus() }
    }

    /**
     * (Re)creates the snapserver process + FIFO. Called by PlaybackService in
     * onCreate BEFORE the tee sink opens the pipe, so the write end always
     * refers to the freshly created FIFO inode.
     */
    fun prepareBroadcast(): String {
        stopBroadcast()
        // A random consecutive port block so multiple capullo apps coexist and the ports aren't a fixed guess.
        // The resolved trio is read back off snapserver.ports to wire the snapclient / NSD / control.
        return SnapserverProcess(
            context,
            STREAM_NAME,
            SnapserverPorts.free(),
            controlSocketName = SnapserverProcess.controlSocketName(context),
        ).also { snapserverProcess = it }.pipeFilepath
    }

    /**
     * Starts snapserver + local snapclient + metadata plugin + NSD + control
     * socket. Idempotent - called on every "playing" transition.
     */
    fun startBroadcast(nowPlaying: StateFlow<NowPlaying>, controller: PlaybackController) {
        if (_state.value.isBroadcasting) return
        if (_state.value.isListening) return // listen-in owns the snapclient/ports
        // Lazily recreated after a listen-in session tore the stack down; the
        // FIFO file is reused so the tee sink's open write end stays valid.
        val snapserver = snapserverProcess
            ?: SnapserverProcess(
                context,
                STREAM_NAME,
                SnapserverPorts.free(),
                controlSocketName = SnapserverProcess.controlSocketName(context),
            ).also { snapserverProcess = it }
        val ports = snapserver.ports
        Log.d(TAG, "Starting broadcast stack")
        // Plugin must be listening before snapserver spawns libsnapcontrol.so. The engine's
        // SnapcontrolPlugin is contract-driven: a StateFlow<NowPlaying> (read) + a PlaybackController
        // (transport), replacing Telecloud's former fat SnapcontrolCallbacks.
        snapcontrolPlugin = SnapcontrolPlugin(
            nowPlaying,
            controller,
            scope.coroutineContext[Job]!!,
            // Bind the SAME per-app name the snapserver told libsnapcontrol.so to connect to.
            socketName = snapserver.controlSocketName,
        )
            .also {
                it.isStreamLocked = _state.value.isStreamLocked
                it.start()
            }
        snapserverJob = scope.launch { snapserver.start() }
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
        startControl("localhost", ports.httpPort)
        _state.update { it.copy(isBroadcasting = true, broadcastHttpPort = ports.httpPort) }
    }

    fun notifyPropertiesChanged() {
        snapcontrolPlugin?.notifyPropertiesChanged()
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
        destroySnapclientProcess()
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
        if (snapserverProcess == null && snapcontrolPlugin == null) return
        Log.d(TAG, "Stopping broadcast stack")
        nsdRegistrar?.stop()
        nsdRegistrar = null
        snapcontrolPlugin?.stop()
        snapcontrolPlugin = null
        stopControl()
        stopLocalSnapclient()
        snapserverJob?.cancel()
        snapserverJob = null
        snapserverProcess = null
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
                listenState = SnapclientProcess.ConnectionState.STARTING,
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
        savedLat = 0
        lastPersistedVol = 100
        lastPersistedLat = 0
        settingsRepository.snapclientChannel = "stereo"
        settingsRepository.snapclientVolume = 100
        settingsRepository.snapclientLatency = 0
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
        snapclientProcess?.setChannel(channel)
        settingsRepository.snapclientChannel = channel
        val localId = localClientId.takeIf { it.isNotEmpty() } ?: return
        renameClientWithChannel(localId, channel)
    }

    /** Change any client's channel by re-tagging its name; if it's us, also
     *  switch the live audio channel. */
    fun changeClientChannel(clientId: String, channel: String) {
        renameClientWithChannel(clientId, channel)
        if (clientId == localClientId || clientId.contains(localClientId) || localClientId.contains(clientId)) {
            _state.update { it.copy(snapclientChannel = channel) }
            snapclientProcess?.setChannel(channel)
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
        snapcontrolPlugin?.isStreamLocked = locked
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
        destroySnapclientProcess()
        speakerReleased = false
        currentSnapclientHost = host
        currentSnapclientPort = port
        currentSnapclientScheme = scheme
        localChannelTagSet = false
        // Restore this device's saved spatial role for the new connection: channel seeds the initial
        // tag; volume/latency are re-applied once the client appears (restoreOwnVolLat).
        volLatRestored = false
        volLatApplied = false
        savedVol = settingsRepository.snapclientVolume
        savedLat = settingsRepository.snapclientLatency
        _state.update { it.copy(snapclientChannel = settingsRepository.snapclientChannel) }
        launchSnapclientProcess(host, port, scheme)
        // Request audio focus so the foreground app owns the speaker. On loss the local snapclient is
        // stopped (broadcast continues); on regain it's restarted with the same host/port/scheme.
        val focus = audioFocus ?: AudioFocusController(
            context,
            // Run inline: AudioFocusController already calls these on the main thread, which is
            // where every other start/stop of the client runs. Hopping to Dispatchers.IO let a
            // pause race a concurrent launch and destroy a client whose supervisor job hadn't been
            // stored yet, so that supervisor kept restarting it over the app that took the speaker.
            onPause = { destroySnapclientProcess() },
            onResume = { relaunchSnapclient() },
        ).also { audioFocus = it }
        focus.request()
    }

    /** Starts the local snapclient again with the target of its session, if it was stopped. */
    private fun relaunchSnapclient() {
        val h = currentSnapclientHost
        if (h != null && snapclientProcess == null) {
            launchSnapclientProcess(h, currentSnapclientPort, currentSnapclientScheme)
        }
    }

    /**
     * Start the local snapclient and keep it running until somebody actually asks it to stop.
     *
     * `libsnapclient.so` can exit on its own, and nothing used to notice: [SnapclientProcess.start]
     * returned normally, this job simply completed, and [snapclientProcess] stayed non-null so even
     * the focus-regain path's `snapclientProcess == null` guard refused to act. The device then
     * played nothing while the broadcast carried on to every remote listener, with no UI trace.
     *
     * THE TRAP THIS AVOIDS. [destroySnapclientProcess] stops the client with `destroyForcibly()`,
     * which from inside `start()` looks exactly like a crash. A supervisor keyed on "the process is
     * gone" would restart the client the instant [AudioFocusController] paused it and play over
     * whatever app just took the speaker, which is the behaviour that controller exists to prevent.
     * So the signal is the JOB: [destroySnapclientProcess] cancels this coroutine before destroying
     * the process, so `isActive` is already false when `start()` returns and the loop ends.
     *
     * Every start and stop of the client runs on the main thread (the focus callbacks included),
     * so a supervisor can't be left running for a client that was already replaced; as a backstop
     * it also quits as soon as [snapclientProcess] no longer points at its own client.
     */
    private fun launchSnapclientProcess(host: String, port: Int, scheme: String) {
        val sc = SnapclientProcess(context).also { snapclientProcess = it }
        snapclientStateJob = scope.launch {
            sc.connectionState.collect { s -> _state.update { it.copy(listenState = s) } }
        }
        snapclientJob = scope.launch {
            var backoffMs = SNAPCLIENT_RETRY_MIN_MS
            while (isActive && snapclientProcess === sc) {
                // Re-read every launch: live channel changes (setLocalChannel, changeClientChannel,
                // syncLocalChannelFromName) only update state + the running client's socket, so a
                // value captured once would relaunch an L/R pair on its pre-change channel.
                val startedAt = SystemClock.elapsedRealtime()
                sc.start(host, port, _state.value.snapclientChannel, scheme = scheme)
                if (!isActive || snapclientProcess !== sc) break
                // A run that outlived the max backoff was healthy: the next fault is a fresh one-off
                // and gets the short delay again rather than inheriting a long session's backoff.
                if (SystemClock.elapsedRealtime() - startedAt >= SNAPCLIENT_RETRY_MAX_MS) {
                    backoffMs = SNAPCLIENT_RETRY_MIN_MS
                }
                Log.w(TAG, "local snapclient exited on its own - restarting in ${backoffMs}ms")
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(SNAPCLIENT_RETRY_MAX_MS)
            }
        }
    }

    private fun destroySnapclientProcess() {
        snapclientStateJob?.cancel()
        snapclientStateJob = null
        snapclientJob?.cancel()
        snapclientJob = null
        snapclientProcess?.destroy()
        snapclientProcess = null
    }

    // The session of the local snapclient ends (broadcast stopped, listen-in left or replaced):
    // nothing the earphones rule held is left to undo.
    private fun stopLocalSnapclient() {
        destroySnapclientProcess()
        currentSnapclientHost = null
        speakerReleased = false
        audioFocus?.abandon()
        deviceSilence.reset()
    }

    private fun startControl(host: String, httpPort: Int, secure: Boolean = false) {
        stopControl()
        val client = SnapcastControlClient(host, httpPort, secure).also { controlClient = it }
        controlJob = scope.launch {
            client.initialize()
            client.notifications.collect { notif ->
                when (notif) {
                    is ServerGetStatusResponse -> applyServer(notif.result)
                    is ServerOnUpdate -> applyServer(notif.params)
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
                    is ClientOnConnect,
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
    }

    private suspend fun applyServer(result: ServerStatusResult) {
        // A calibration reference tap is a connected client but not a speaker. Dropping it here,
        // where every status funnels through, keeps it out of the control sheet, the device count
        // and reset-all at once.
        val groups = result.server.groups.withoutReferenceTaps()
        _state.update {
            it.copy(
                groups = groups,
                streamId = groups.firstOrNull()?.streamId ?: it.streamId,
            )
        }
        mergeGroupsIfNeeded(groups)
        maybeSetInitialChannelTag(groups)
        syncLocalChannelFromName(groups)
        restoreOwnVolLat(groups)
        // Read the active stream's properties on connect so listen-in now-playing
        // shows immediately instead of waiting for the next OnProperties push
        if (_state.value.isListening) {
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
            .find { it.id == localId || it.id.contains(localId) } ?: return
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
            .find { it.id == localId || it.id.contains(localId) } ?: return
        val tag = Regex("\\s*\\[([LRS])]$").find(client.config.name)?.groupValues?.get(1) ?: return
        val newChannel = when (tag) {
            "L" -> "left"
            "R" -> "right"
            else -> "stereo"
        }
        if (newChannel != _state.value.snapclientChannel) {
            _state.update { it.copy(snapclientChannel = newChannel) }
            snapclientProcess?.setChannel(newChannel)
            settingsRepository.snapclientChannel = newChannel
        }
    }

    // Restore this device's saved volume/latency onto its own snapclient on connect; persistence is
    // handled by the init collector. Gated by volLatRestored - set only once the server reflects the
    // saved values - so the transient connect-time default can't be persisted over saved.
    private fun restoreOwnVolLat(groups: List<Group>) {
        if (volLatRestored) return
        val localId = localClientId.takeIf { it.isNotEmpty() } ?: return
        val own = groups.flatMap { it.clients }
            .find { it.id == localId || it.id.contains(localId) } ?: return
        val vol = own.config.volume.percent
        val lat = own.config.latency
        if (vol == savedVol && lat == savedLat) {
            volLatRestored = true
            lastPersistedVol = vol
            lastPersistedLat = lat
        } else if (!volLatApplied) {
            volLatApplied = true
            scope.launch {
                controlClient?.sendSetVolume(own.id, own.config.volume.muted, savedVol)
                controlClient?.sendSetLatency(own.id, savedLat)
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

        /** Backoff bounds for restarting a local snapclient that exited on its own. Starts short
         *  so a one-off native fault is inaudible, and caps so a genuinely broken target (server
         *  gone, host unroutable) keeps retrying without spinning. */
        private const val SNAPCLIENT_RETRY_MIN_MS = 1_000L
        private const val SNAPCLIENT_RETRY_MAX_MS = 30_000L

        /** The Snapcast stream `name=` identity for this app (web player + snapclients). */
        private const val STREAM_NAME = "TelecloudRadio"
    }
}
