package tech.capullo.telecloudradio.snapcast

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tech.capullo.audio.calibration.AndroidOsVolume
import tech.capullo.audio.calibration.CalClient
import tech.capullo.audio.calibration.CalibrationAsker
import tech.capullo.audio.calibration.CalibrationHost
import tech.capullo.audio.calibration.CalibrationOffer
import tech.capullo.audio.calibration.CalibrationState
import tech.capullo.audio.calibration.FileAlignmentMemory
import tech.capullo.audio.calibration.FileCalibrationHistory
import tech.capullo.audio.calibration.FileCalibrationJournal
import tech.capullo.audio.calibration.FileCalibrationLog
import tech.capullo.audio.calibration.FileOsVolumeJournal
import tech.capullo.audio.calibration.OsVolumeBoost
import tech.capullo.audio.calibration.ProbeMixer
import tech.capullo.audio.snapcast.Group
import tech.capullo.audio.snapcast.SnapcastControlClient
import tech.capullo.audio.snapcast.StreamMetadata
import tech.capullo.audio.snapcast.deviceState
import tech.capullo.audio.ui.DeviceSilenceText
import tech.capullo.telecloudradio.data.SettingsRepository
import java.util.concurrent.ConcurrentHashMap

/**
 * The speaker calibration in this app: the ultrasound run of capullo-audio ([CalibrationHost]) on
 * the phone that broadcasts, and what a phone that listens does for its broadcaster's run (its
 * button asks for one, its media volume follows the run's lease).
 *
 * Ported from QuantumCast's PlaybackService on 2026-12-24. What is the app's own stays here: where
 * the records live, which clients the server reports, how the lease and the answers to requests
 * reach the stream metadata. [SnapcastManager] owns the server, the control connection and the
 * local snapclient, and tells this class what happens to them.
 */
internal class SpeakerCalibration(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: SettingsRepository,
    /** The control connection, to this phone's own server or to the one it listens to. */
    private val control: () -> SnapcastControlClient?,
    /** The clients as that server reports them. */
    private val groups: () -> List<Group>,
    private val localClientId: () -> String,
    /** The probe mixer of this phone's own server; null while it does not broadcast. */
    private val probes: () -> ProbeMixer?,
    private val isStreamLocked: () -> Boolean,
    /** This phone's broadcast plays, as its stream tells the phones that listen. */
    private val broadcastPlays: () -> Boolean,
    private val suppressFocusLosses: (Boolean) -> Unit,
    /** One line on what plays, for the run's record. */
    private val nowPlaying: () -> String,
    /** Puts a request id into the local snapclient's state, or takes it out (null). */
    askBroadcaster: (requestId: String?) -> Unit,
) {

    // What a calibration logged, kept when logcat has turned over. `--es dbg callog` copies it out.
    private val runLog = FileCalibrationLog(context)

    private val host = CalibrationHost(
        context = context,
        control = control,
        connectedClients = {
            groups().flatMap { it.clients }.filter { it.connected }.map {
                CalClient(
                    id = it.id,
                    name = it.config.name,
                    latencyMs = it.config.latency,
                    volumePercent = it.config.volume.percent,
                    muted = it.config.volume.muted,
                    outputVolume = it.deviceState.outputVolume,
                    outputType = it.deviceState.outputType,
                )
            }
        },
        // Every client, connected or not: see the parameter's own note.
        clientLatencies = {
            groups().flatMap { it.clients }.associate { it.id to it.config.latency }
        },
        localClientId = localClientId,
        publishOsBoost = { targets, leaseMs ->
            publish(LEASE_KEY, CalBoostLease.format(targets, System.currentTimeMillis() + leaseMs))
        },
        suppressAudioFocusLosses = suppressFocusLosses,
        nowPlaying = nowPlaying,
        refreshStatus = { control()?.sendGetStatus() },
        // Undoes a run that a process death interrupted: see recoverInterrupted.
        journal = FileCalibrationJournal(context),
        history = FileCalibrationHistory(context),
        runLog = runLog,
        // What the runs learned per speaker. Forgotten for a speaker whose client connects again
        // (it may play through another output), for all when this phone's own output changes.
        alignment = FileAlignmentMemory(context),
        raiseVolumes = { settings.calibrationRaiseVolume.value },
        boostCeilingPercent = { settings.calibrationMaxVolumePercent.value },
    )

    /** A listening phone's requests to its broadcaster, through its own snapclient's state. */
    private val asker = CalibrationAsker(scope, askBroadcaster)

    /**
     * The calibration the clients sheet shows: this phone's own run, or, on a phone that listens
     * to a broadcaster that takes requests, that broadcaster's run as it tells it.
     */
    val state: StateFlow<CalibrationState> = combine(host.state, asker.state) { own, asked ->
        if (asked != null && own !is CalibrationState.Running) asked else own
    }.stateIn(scope, SharingStarted.Eagerly, CalibrationState.Idle)

    /** True while this phone listens to a broadcaster that takes requests: its button asks. */
    val offered: StateFlow<Boolean> =
        asker.state.map { it != null }.stateIn(scope, SharingStarted.Eagerly, false)

    private val _metadata = MutableStateFlow<Map<String, String>>(emptyMap())

    /**
     * What this broadcaster's stream metadata says about the calibration: a run's volume lease
     * ([CalBoostLease]) and its word on requests ([CalibrationOffer]). Empty while it does not
     * broadcast. PlaybackService adds it to the now-playing it publishes.
     */
    val metadata: StateFlow<Map<String, String>> = _metadata.asStateFlow()

    private fun publish(key: String, value: String?) = _metadata.update {
        if (value == null) it - key else it + (key to value)
    }

    // --- The phone that broadcasts ---

    /** The last request answered: its id, and why it did not run (null: it ran). */
    @Volatile private var answer: Pair<String, String?>? = null

    @Volatile private var offerJob: Job? = null

    /** Per client, the request id answered last: the server hands a client's state on again after
     *  each of its hellos, and the same id must not run twice. */
    private val answered = ConcurrentHashMap<String, String>()

    /**
     * The calibrate button on the phone that broadcasts: the ultrasound run, probes mixed into
     * this server's stream, one speaker at a time. [askedBy]: the listening phone whose request it
     * answers. Every reason it cannot start is published on [state] and logged.
     */
    fun start(askedBy: String? = null) {
        if (host.isRunning) {
            Log.w(TAG, "calibrate ignored: a run is already in progress")
            return
        }
        if (!microphoneGranted()) return host.refuse("microphone permission not granted")
        val mixer = probes() ?: return host.refuse(NOT_BROADCASTING)
        if (!broadcastPlays()) return host.refuse(BROADCAST_PAUSED)
        host.start(scope, mixer, askedBy)
    }

    /**
     * Forgets what the runs learned and sets every connected speaker's latency to 0, only while
     * this phone broadcasts. Returns what to tell the user, also when it refused.
     */
    fun startFresh(): String = when {
        host.isRunning -> "A calibration is running: start fresh after it"
        host.startFresh(scope, broadcasting = probes() != null) ->
            "Every speaker forgotten and at latency 0. Calibrate to align them again"
        else -> (host.state.value as? CalibrationState.Failed)?.reason ?: "Start fresh did not run"
    }

    /** The broadcast is up: from here this phone takes its clients' requests and tells them how
     *  its runs go. */
    fun onBroadcastStarted() {
        answer = null
        offerJob = scope.launch { CalibrationOffer.paced(host.state).collect { publishOffer(it) } }
    }

    fun onBroadcastStopped() {
        offerJob?.cancel()
        offerJob = null
        _metadata.value = emptyMap()
    }

    /**
     * Undoes a run that a process death interrupted, from its journal. For the first status of a
     * control connection to this phone's own server, before any request is answered: the journal
     * holds that server's clients, and nothing of it belongs on another phone's server.
     */
    suspend fun recoverInterrupted() {
        host.recoverInterrupted()
    }

    /**
     * Answers the requests in [groups], the clients of this phone's own server, that it has not
     * answered yet: each once, run or refused, and the answer goes to every client in the stream
     * metadata. Refused while the stream is locked (a client may then touch only its own card, and
     * the run mutes and rewrites every speaker), while a run is going on, without the microphone
     * permission, and while the broadcast is paused ([BROADCAST_PAUSED]).
     */
    fun answerRequests(groups: List<Group>) {
        if (offerJob == null) return
        for (client in groups.flatMap { it.clients }) {
            val id = client.deviceState.calibrate ?: continue
            if (answered.put(client.id, id) == id) continue
            val who = client.config.name.replace(CHANNEL_TAG, "").trim()
                .ifBlank { client.host.name }
            val refused = when {
                isStreamLocked() -> "the stream is locked"
                host.isRunning -> "a calibration is already running"
                !microphoneGranted() -> "it has no microphone permission"
                !broadcastPlays() -> BROADCAST_PAUSED
                else -> null
            }
            Log.i(TAG, "calibration asked by $who ($id): ${refused ?: "it runs"}")
            if (refused == null) start(askedBy = who)
            answer = id to refused
            publishOffer(host.state.value)
        }
    }

    private fun publishOffer(state: CalibrationState) {
        val last = answer
        val offer = CalibrationOffer(state, last?.first, last?.second)
        publish(CalibrationOffer.METADATA_KEY, offer.toJson())
    }

    /** A client of this phone's own server connected again: see [CalibrationHost.forgetSpeaker].
     *  File I/O: not on the main thread. */
    fun onClientConnected(clientId: String) = host.forgetSpeaker(clientId)

    /**
     * This phone's earphones or speaker went away ([disconnected]) or another output connected.
     * It is the reference speaker of its runs: one that goes on is stopped when its output goes
     * away, and every speaker was measured against the output of before.
     */
    fun onOutputChanged(disconnected: Boolean) {
        if (disconnected) host.stop(DeviceSilenceText.CALIBRATION_STOPPED)
        scope.launch { host.forgetAllSpeakers() }
    }

    // --- The phone that listens, and every phone's own media volume ---

    /** This phone's media volume for a run, leased: it goes back by itself when the broadcaster
     *  stops renewing. See [OsVolumeBoost]. */
    private val osVolume = OsVolumeBoost(AndroidOsVolume(context), FileOsVolumeJournal(context))
    private var leaseTicker: Job? = null

    init {
        // A raised volume that a process death left behind, before anything else touches it. The
        // broadcaster's journal cannot cover it: the media volume is not server state.
        scope.launch {
            if (osVolume.recover()) {
                Log.w(TAG, "media volume put back after an interrupted calibration")
            }
        }
    }

    /**
     * The calibrate button on a phone that listens: asks the broadcaster for its run.
     * [serverHost] is the broadcaster's host name as its server reports it; its client's name in
     * the list, when it has one, is what the user knows it by.
     */
    fun ask(serverHost: String, fallbackName: String) {
        val name = groups().flatMap { it.clients }.find { it.host.name == serverHost }
            ?.config?.name?.replace(CHANNEL_TAG, "")?.trim().orEmpty()
            .ifBlank { serverHost }.ifBlank { fallbackName }
        asker.ask(name)
    }

    /**
     * The metadata of the stream this phone plays, its own broadcast's included: the broadcaster
     * raises its own phone through the same lease. Null [metadata] is an event without any (a
     * play, a pause), which says nothing about the calibration.
     */
    fun onStreamMetadata(metadata: StreamMetadata?, listening: Boolean) {
        if (metadata == null) return
        applyLease(metadata.calBoost)
        if (listening) asker.onOffer(CalibrationOffer.parse(metadata.calibration))
    }

    /** The control connection is gone: no broadcaster to ask. A lease held runs out by itself. */
    fun onControlStopped() = asker.onOffer(null)

    /**
     * Takes, renews or gives back the lease on this phone's media volume. A lease that names only
     * other phones gives it back, as one that is gone does.
     */
    private fun applyLease(raw: String?) {
        if (raw.isNullOrEmpty()) return releaseLease()
        val localId = localClientId().takeIf { it.isNotEmpty() } ?: return
        val entry = CalBoostLease.entryFor(raw, localId) ?: return releaseLease()
        val lease = CalBoostLease.read(entry) ?: return
        val now = System.currentTimeMillis()
        if (lease.expiryMs <= now) return // stale: the clocks differ, or it arrived late
        // The expiry is on the broadcaster's clock. One that runs behind this phone's would hand
        // out a lease of hours, and the lease would no longer bound anything.
        val leaseMs = minOf(lease.expiryMs - now, MAX_CLIENT_LEASE_MS)
        if (osVolume.apply(lease.percent, now, leaseMs)) startLeaseTicker()
    }

    @Synchronized
    private fun releaseLease() {
        if (osVolume.isBoosted) {
            osVolume.release()
            Log.i(TAG, "media volume lease given back")
        }
        leaseTicker?.cancel()
        leaseTicker = null
    }

    /** Puts the volume back when the broadcaster stops renewing the lease. */
    @Synchronized
    private fun startLeaseTicker() {
        if (leaseTicker?.isActive == true) return
        leaseTicker = scope.launch {
            while (osVolume.isBoosted) {
                delay(LEASE_TICK_MS)
                if (osVolume.expireIfLapsed(System.currentTimeMillis())) {
                    Log.w(TAG, "media volume lease ran out: volume put back")
                }
            }
        }
    }

    private fun microphoneGranted(): Boolean {
        val state = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
        return state == PackageManager.PERMISSION_GRANTED
    }

    private companion object {
        /** The library's tag, so that one `logcat -s Calibration` shows the host's lines and
         *  these together. */
        const val TAG = "Calibration"

        /** The metadata key of the lease ([StreamMetadata.calBoost]). */
        const val LEASE_KEY = "calBoost"

        /** The refusal on a phone that listens: QuantumCast's words for the same case. */
        const val NOT_BROADCASTING =
            "this phone does not broadcast: its broadcaster runs the calibration"

        /** Why a paused broadcaster does not calibrate, on its own sheet and in its answer to a
         *  phone that asks: no PCM carries the probes, and 30 s into a pause this phone's own
         *  client, the reference speaker, has left the server (SnapcastManager.releaseSpeaker).
         *  QuantumCast says the same words. */
        const val BROADCAST_PAUSED = "the broadcast is paused"

        /** The channel tag the apps put at the end of a client's name. */
        val CHANNEL_TAG = Regex("\\s*\\[[LRS]]$")

        /** How often a phone with a raised volume looks at its lease, ms. Short against the
         *  lease, so that the volume comes back soon after a broadcaster stops renewing.
         *  QuantumCast's value (`CAL_BOOST_TICK_MS`). */
        const val LEASE_TICK_MS = 2_000L

        /** The longest lease this phone honours, ms, whatever expiry the broadcaster sends.
         *  Above the broadcaster's own lease, so that a healthy run is never cut short.
         *  QuantumCast's value (`MAX_CLIENT_LEASE_MS`). */
        const val MAX_CLIENT_LEASE_MS = 240_000L
    }
}
