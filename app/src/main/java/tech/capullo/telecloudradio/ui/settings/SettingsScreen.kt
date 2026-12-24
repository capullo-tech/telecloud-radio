package tech.capullo.telecloudradio.ui.settings

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tech.capullo.audio.lyrics.LyricsTiming
import tech.capullo.audio.ui.BalanceControls
import tech.capullo.audio.ui.DeviceSilenceControls
import tech.capullo.audio.ui.StartFreshDialog
import tech.capullo.audio.ui.WebPlayerToggles
import tech.capullo.source.telegram.data.telegram.TelegramChat
import tech.capullo.telecloudradio.MiniPlayerHeight
import tech.capullo.telecloudradio.data.SettingsRepository
import tech.capullo.telecloudradio.data.ThemeMode
import tech.capullo.telecloudradio.data.db.StationInfo
import tech.capullo.telecloudradio.data.playlist.ActiveTrackRepository
import tech.capullo.telecloudradio.data.playlist.PlaylistRepository
import tech.capullo.telecloudradio.data.telegram.TelegramRepository
import tech.capullo.telecloudradio.player.DownloadManager
import tech.capullo.telecloudradio.snapcast.SnapcastManager
import tech.capullo.telecloudradio.util.ANNOUNCEMENT_SAMPLE_URL
import tech.capullo.telecloudradio.util.DEFAULT_ANNOUNCEMENT_TEMPLATE
import tech.capullo.telecloudradio.util.postFailureMessage
import tech.capullo.telecloudradio.util.renderAnnouncement
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val downloadManager: DownloadManager,
    private val playlistRepository: PlaylistRepository,
    private val telegramRepository: TelegramRepository,
    private val activeTrackRepository: ActiveTrackRepository,
    private val snapcastManager: SnapcastManager,
) : ViewModel() {

    var rebuildDone by mutableStateOf(false)
        private set

    var stations by mutableStateOf<List<StationInfo>>(emptyList())
        private set

    fun loadStations() {
        viewModelScope.launch { stations = playlistRepository.getStations() }
    }

    // Candidates for the public-link announcement dropdown (groups + channels). Loaded lazily
    // when the dropdown is first expanded; the persisted selection itself lives in settings.
    var notifyChats by mutableStateOf<List<TelegramChat>>(emptyList())
        private set

    fun loadNotifyChats() {
        viewModelScope.launch {
            runCatching { telegramRepository.getAudioGroups() }
                .onSuccess { notifyChats = it }
        }
    }

    // chatId → local path of the downloaded crisp avatar, so re-opening the dropdown (or
    // recomposing it) doesn't re-download. Mirrors GroupSelectorViewModel.chatPhotoPath.
    private val photoPathCache = ConcurrentHashMap<Long, String>()

    suspend fun chatPhotoPath(chat: TelegramChat): String? {
        photoPathCache[chat.id]?.let { return it }
        val fileId = chat.photoFileId ?: return null
        val path = telegramRepository.downloadChatPhoto(fileId)
            ?.takeIf { it.isNotEmpty() && File(it).exists() }
            ?: return null
        photoPathCache[chat.id] = path
        return path
    }

    val broadcastNotifyChatId: Long get() = settings.broadcastNotifyChatId
    val broadcastNotifyChatTitle: String get() = settings.broadcastNotifyChatTitle

    fun setBroadcastNotifyChannel(chatId: Long, title: String) {
        settings.broadcastNotifyChatId = chatId
        settings.broadcastNotifyChatTitle = title
    }

    val broadcastNotifyTemplate: String get() = settings.broadcastNotifyTemplate

    fun setBroadcastNotifyTemplate(value: String) {
        settings.broadcastNotifyTemplate = value
    }

    // Station shown in the preview / test post: the live broadcast's station when one is
    // active (the station the real announcement would use), else the last selected; the
    // renderer applies the "Telecloud Radio" fallback when it's blank.
    val previewStation: String
        get() = activeTrackRepository.activePlayback.value?.chatTitle ?: settings.lastGroupTitle

    var testPostInFlight by mutableStateOf(false)
        private set

    private val _testPostResult = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val testPostResult: SharedFlow<String> = _testPostResult.asSharedFlow()

    fun sendTestPost() {
        val chatId = settings.broadcastNotifyChatId
        if (chatId == 0L || testPostInFlight) return
        testPostInFlight = true
        viewModelScope.launch {
            val text = renderAnnouncement(
                settings.broadcastNotifyTemplate,
                previewStation,
                ANNOUNCEMENT_SAMPLE_URL,
            )
            val channel = settings.broadcastNotifyChatTitle.ifBlank { "the selected channel" }
            runCatching { telegramRepository.sendMessage(chatId, text) }
                .onSuccess { _testPostResult.tryEmit("Test message sent to $channel") }
                .onFailure {
                    // runCatching traps CancellationException: clearing the VM while the send
                    // is suspended must propagate the cancel, not raise a failure snackbar.
                    currentCoroutineContext().ensureActive()
                    _testPostResult.tryEmit(postFailureMessage(it, channel, "the test message"))
                }
            testPostInFlight = false
        }
    }

    // chatId = null rebuilds everything
    fun rebuildLibrary(chatId: Long?) {
        viewModelScope.launch {
            downloadManager.wipeLibrary(chatId)
            rebuildDone = true
        }
    }

    var bufferSizeGb: Float
        get() = settings.bufferSizeGb
        set(value) {
            settings.bufferSizeGb = value
        }

    var rememberLastGroup: Boolean
        get() = settings.rememberLastGroup
        set(value) {
            settings.rememberLastGroup = value
        }

    var sleepTimerMinutes: Int
        get() = settings.sleepTimerMinutes
        set(value) {
            settings.sleepTimerMinutes = value
        }

    val themeMode: StateFlow<ThemeMode> = settings.themeMode
    fun setThemeMode(mode: ThemeMode) = settings.setThemeMode(mode)

    val artTheme: StateFlow<Boolean> = settings.artTheme
    fun setArtTheme(enabled: Boolean) = settings.setArtTheme(enabled)

    val balance: StateFlow<Float> = settings.balance
    fun setBalance(value: Float) = settings.setBalance(value)

    val crossfadeEnabled: StateFlow<Boolean> = settings.crossfadeEnabled
    fun setCrossfadeEnabled(enabled: Boolean) = settings.setCrossfadeEnabled(enabled)

    val crossfadeSeconds: StateFlow<Int> = settings.crossfadeSeconds
    fun setCrossfadeSeconds(value: Int) = settings.setCrossfadeSeconds(value)

    val lyricsOnline: StateFlow<Boolean> = settings.lyricsOnline
    fun setLyricsOnline(enabled: Boolean) = settings.setLyricsOnline(enabled)

    val lyricsCard: StateFlow<Boolean> = settings.lyricsCard
    fun setLyricsCard(enabled: Boolean) = settings.setLyricsCard(enabled)

    val lyricsDelayMs: StateFlow<Int> = settings.lyricsDelayMs
    fun setLyricsDelayMs(value: Int) = settings.setLyricsDelayMs(value)

    // The speakers' own delay, which the timing setting adds to; shown so the number means something.
    val lyricsAutoDelayMs: StateFlow<Long> = snapcastManager.state
        .map { LyricsTiming.autoDelayMs(it.groups, snapcastManager.localClientId) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LyricsTiming.SNAPSERVER_BUFFER_MS)

    val webDebugPanel: StateFlow<Boolean> = settings.webDebugPanel
    fun setWebDebugPanel(value: Boolean) = settings.setWebDebugPanel(value)

    val webAutoplay: StateFlow<Boolean> = settings.webAutoplay
    fun setWebAutoplay(value: Boolean) = settings.setWebAutoplay(value)

    val resumeOnReconnect: StateFlow<Boolean> = settings.resumeOnReconnect
    fun setResumeOnReconnect(value: Boolean) = settings.setResumeOnReconnect(value)

    val reconnectWindowMin: StateFlow<Int> = settings.reconnectWindowMin
    fun setReconnectWindowMin(value: Int) = settings.setReconnectWindowMin(value)

    val resumeOnAppOpen: StateFlow<Boolean> = settings.resumeOnAppOpen
    fun setResumeOnAppOpen(value: Boolean) = settings.setResumeOnAppOpen(value)

    val calibrationRaiseVolume: StateFlow<Boolean> = settings.calibrationRaiseVolume
    fun setCalibrationRaiseVolume(value: Boolean) = settings.setCalibrationRaiseVolume(value)

    val calibrationMaxVolumePercent: StateFlow<Int> = settings.calibrationMaxVolumePercent
    fun setCalibrationMaxVolumePercent(value: Int) = settings.setCalibrationMaxVolumePercent(value)

    // Start fresh works on the phone that broadcasts: its row shows only there.
    val broadcasting: StateFlow<Boolean> = snapcastManager.state
        .map { it.isBroadcasting }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            snapcastManager.state.value.isBroadcasting,
        )

    fun startFreshCalibration() = snapcastManager.startFreshCalibration()

    val customServerName: StateFlow<String> = settings.customServerName
    fun setCustomServerName(value: String) = settings.setCustomServerName(value)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        viewModel.testPostResult.collect { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }
    Scaffold(
        snackbarHost = {
            SnackbarHost(snackbarHostState, modifier = Modifier.padding(bottom = MiniPlayerHeight))
        },
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                // Every row supplies its own 16dp inset, matching QuantumCast, so the
                // container adds none and the dividers stay full-bleed.
                .padding(vertical = 8.dp)
                // Keep the last section clear of the mini-player overlay
                .padding(bottom = MiniPlayerHeight),
        ) {
            val serverName by viewModel.customServerName.collectAsStateWithLifecycle()
            ServerNameRow(
                title = "Server name",
                info = "The name this device shows to others when it broadcasts - in the " +
                    "\"Scanning for local radios\" list and the multiroom client list. " +
                    "Leave blank to use the device name.",
                value = serverName,
                placeholder = android.os.Build.MODEL,
                onCommit = viewModel::setCustomServerName,
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Appearance")
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val themeOptions = listOf(
                ThemeMode.SYSTEM to "System",
                ThemeMode.LIGHT to "Light",
                ThemeMode.DARK to "Dark",
            )
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                themeOptions.forEachIndexed { index, (mode, label) ->
                    SegmentedButton(
                        selected = themeMode == mode,
                        onClick = { viewModel.setThemeMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = themeOptions.size),
                    ) { Text(label) }
                }
            }
            val artTheme by viewModel.artTheme.collectAsStateWithLifecycle()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Colour from album art", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Tint the app with the cover of whatever is playing. Off uses the system " +
                            "colours instead.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = artTheme, onCheckedChange = viewModel::setArtTheme)
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Balance")
            val balance by viewModel.balance.collectAsStateWithLifecycle()
            BalanceControls(value = balance, onValueChange = viewModel::setBalance)

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            var sleepMinutes by remember { mutableStateOf(viewModel.sleepTimerMinutes) }
            IntStepperRow(
                title = "Sleep timer",
                info = "Countdown started from the moon button on the player. When it runs " +
                    "out, the current track finishes and playback pauses.",
                unit = "min",
                value = sleepMinutes,
                range = 5..120,
                step = 5,
                onValueChange = {
                    sleepMinutes = it
                    viewModel.sleepTimerMinutes = it
                },
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Crossfade")
            val crossfadeEnabled by viewModel.crossfadeEnabled.collectAsStateWithLifecycle()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Crossfade between tracks", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Fade each track out while the next one fades in. Off joins tracks " +
                            "back to back with no gap.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = crossfadeEnabled, onCheckedChange = viewModel::setCrossfadeEnabled)
            }
            if (crossfadeEnabled) {
                val crossfadeSeconds by viewModel.crossfadeSeconds.collectAsStateWithLifecycle()
                IntStepperRow(
                    title = "Crossfade length",
                    info = "How long the two tracks overlap. The outgoing track fades out over " +
                        "this long, reaching silence a fraction of a second before its own end.",
                    unit = "s",
                    value = crossfadeSeconds,
                    range = SettingsRepository.CROSSFADE_SECONDS_RANGE,
                    step = 1,
                    onValueChange = viewModel::setCrossfadeSeconds,
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Lyrics")
            val lyricsCard by viewModel.lyricsCard.collectAsStateWithLifecycle()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Lyrics card", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (lyricsCard) {
                            "The player shows the current lyric line. Tap it for all lyrics, " +
                                "hold it for the slim tab."
                        } else {
                            "Off: a slim Lyrics tab. Tap it for the lyrics, hold it for the card."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = lyricsCard, onCheckedChange = viewModel::setLyricsCard)
            }
            val lyricsOnline by viewModel.lyricsOnline.collectAsStateWithLifecycle()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Look up lyrics online", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Lyrics come from LRCLIB, which receives the artist, title and length of " +
                            "each track that plays. Off shows only lyrics saved by earlier lookups.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = lyricsOnline, onCheckedChange = viewModel::setLyricsOnline)
            }
            val lyricsDelayMs by viewModel.lyricsDelayMs.collectAsStateWithLifecycle()
            val lyricsAutoDelayMs by viewModel.lyricsAutoDelayMs.collectAsStateWithLifecycle()
            IntStepperRow(
                title = "Lyrics timing",
                info = "Added to the speakers' $lyricsAutoDelayMs ms delay. More shows lyrics " +
                    "later. A single song's lyrics can be moved from the lyrics view.",
                unit = "ms",
                value = lyricsDelayMs,
                range = SettingsRepository.LYRICS_DELAY_MS_RANGE,
                step = SettingsRepository.LYRICS_DELAY_STEP_MS,
                onValueChange = viewModel::setLyricsDelayMs,
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Earphones and speakers")
            val resumeOnReconnect by viewModel.resumeOnReconnect.collectAsStateWithLifecycle()
            val reconnectWindowMin by viewModel.reconnectWindowMin.collectAsStateWithLifecycle()
            val resumeOnAppOpen by viewModel.resumeOnAppOpen.collectAsStateWithLifecycle()
            DeviceSilenceControls(
                resumeOnReconnect = resumeOnReconnect,
                onResumeOnReconnectChange = viewModel::setResumeOnReconnect,
                reconnectWindowMin = reconnectWindowMin,
                onReconnectWindowChange = viewModel::setReconnectWindowMin,
                resumeOnAppOpen = resumeOnAppOpen,
                onResumeOnAppOpenChange = viewModel::setResumeOnAppOpen,
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Speaker calibration")
            val calibrationRaiseVolume by viewModel.calibrationRaiseVolume
                .collectAsStateWithLifecycle()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Raise phone volumes while calibrating",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Every phone's media volume goes up for the calibration, then back. " +
                            "A phone at 0 stays at 0.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = calibrationRaiseVolume,
                    onCheckedChange = viewModel::setCalibrationRaiseVolume,
                )
            }
            if (calibrationRaiseVolume) {
                val calibrationMaxVolumePercent by viewModel.calibrationMaxVolumePercent
                    .collectAsStateWithLifecycle()
                IntStepperRow(
                    title = "Volume while calibrating",
                    info = "Percent of each phone's range. A phone already louder stays as it is.",
                    unit = "%",
                    value = calibrationMaxVolumePercent,
                    range = SettingsRepository.CALIBRATION_MAX_VOLUME_PERCENT_RANGE,
                    step = SettingsRepository.CALIBRATION_MAX_VOLUME_PERCENT_STEP,
                    onValueChange = viewModel::setCalibrationMaxVolumePercent,
                )
            }
            val broadcasting by viewModel.broadcasting.collectAsStateWithLifecycle()
            if (broadcasting) {
                var confirmStartFresh by remember { mutableStateOf(false) }
                if (confirmStartFresh) {
                    StartFreshDialog(
                        onConfirm = viewModel::startFreshCalibration,
                        onDismiss = { confirmStartFresh = false },
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { confirmStartFresh = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text("Start fresh", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Forget what calibrations learned about each speaker and set every " +
                            "latency to 0.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Web player")
            val webAutoplay by viewModel.webAutoplay.collectAsStateWithLifecycle()
            val webDebugPanel by viewModel.webDebugPanel.collectAsStateWithLifecycle()
            WebPlayerToggles(
                autostart = webAutoplay,
                onAutostartChange = viewModel::setWebAutoplay,
                debugPanel = webDebugPanel,
                onDebugPanelChange = viewModel::setWebDebugPanel,
            )

            // Where to post the public link when it comes up. Plain prefs-backed selection
            // (id + display title), so the row holds a local mutableStateOf and writes through,
            // same as the stepper rows below. The chat list loads lazily on first expand.
            var notifySelection by remember {
                mutableStateOf(viewModel.broadcastNotifyChatId to viewModel.broadcastNotifyChatTitle)
            }
            var notifyExpanded by remember { mutableStateOf(false) }
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("Announce public link in Telegram", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Post the link to the chosen channel or group when you turn it on " +
                        "(Cloudflare in the multiroom QR).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ExposedDropdownMenuBox(
                    expanded = notifyExpanded,
                    onExpandedChange = {
                        notifyExpanded = it
                        if (it) viewModel.loadNotifyChats()
                    },
                ) {
                    OutlinedTextField(
                        value = if (notifySelection.first == 0L) {
                            "Off"
                        } else {
                            notifySelection.second.ifBlank { "Chat ${notifySelection.first}" }
                        },
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = notifyExpanded)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                    )
                    ExposedDropdownMenu(
                        expanded = notifyExpanded,
                        onDismissRequest = { notifyExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Off") },
                            onClick = {
                                notifySelection = 0L to ""
                                viewModel.setBroadcastNotifyChannel(0L, "")
                                notifyExpanded = false
                            },
                        )
                        viewModel.notifyChats.forEach { chat ->
                            DropdownMenuItem(
                                text = { Text(chat.title) },
                                leadingIcon = {
                                    NotifyChatAvatar(chat, viewModel::chatPhotoPath)
                                },
                                onClick = {
                                    notifySelection = chat.id to chat.title
                                    viewModel.setBroadcastNotifyChannel(chat.id, chat.title)
                                    notifyExpanded = false
                                },
                            )
                        }
                    }
                }
            }

            // Announcement message template. The field prefills from pref.ifBlank { default } on
            // every entry, so a blank field re-shows the default; the pref itself is stored raw
            // (never the pre-filled default), so a future default change still reaches users who
            // never edited. Keystrokes and chip inserts write through verbatim.
            var template by remember {
                mutableStateOf(
                    TextFieldValue(
                        viewModel.broadcastNotifyTemplate.ifBlank { DEFAULT_ANNOUNCEMENT_TEMPLATE },
                    ),
                )
            }
            var confirmTestPost by remember { mutableStateOf(false) }
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("Announcement message", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("{{url}}", "{{station}}").forEach { token ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                val sel = template.selection
                                val newText = template.text.substring(0, sel.min) + token +
                                    template.text.substring(sel.max)
                                template = TextFieldValue(newText, TextRange(sel.min + token.length))
                                viewModel.setBroadcastNotifyTemplate(newText)
                            },
                            label = { Text(token) },
                        )
                    }
                }
                OutlinedTextField(
                    value = template,
                    onValueChange = {
                        template = it
                        viewModel.setBroadcastNotifyTemplate(it.text)
                    },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Tap a tag to insert it. Leave blank to use the default template.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (template.text.isNotBlank() && "{{url}}" !in template.text) {
                    Text(
                        "No {{url}} in the message - the public link will be added at the end.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    "Preview (sample link)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    renderAnnouncement(template.text, viewModel.previewStation, ANNOUNCEMENT_SAMPLE_URL),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(
                    onClick = { confirmTestPost = true },
                    enabled = notifySelection.first != 0L && !viewModel.testPostInFlight,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Send test message")
                }
            }

            if (confirmTestPost) {
                AlertDialog(
                    onDismissRequest = { confirmTestPost = false },
                    title = { Text("Send test message?") },
                    text = {
                        Text(
                            "A test announcement with a sample link will be posted to " +
                                "${notifySelection.second.ifBlank { "the selected channel" }} - subscribers will see it.",
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmTestPost = false
                            viewModel.sendTestPost()
                        }) { Text("Send") }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmTestPost = false }) { Text("Cancel") }
                    },
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // Compact rows (label + info-behind-(i) + tight control), ported from QC's
            // dense Settings. Buffer and sleep use +/- steppers with
            // tap-to-type. NOTE: the VM exposes these as plain store-backed
            // vars (not snapshot state), so each row holds a local mutableStateOf and
            // writes through - reading the var alone won't recompose. Buffer is stored as
            // fractional GB (Float) but stepped in whole GB, so round on read + widen on write.
            var bufferGb by remember {
                mutableStateOf(viewModel.bufferSizeGb.roundToInt().coerceAtLeast(1))
            }
            IntStepperRow(
                title = "Download buffer",
                info = "Maximum disk space for downloaded tracks (GB). " +
                    "The oldest track is deleted when the buffer is full.",
                unit = "GB",
                value = bufferGb,
                range = 1..50,
                step = 1,
                onValueChange = {
                    bufferGb = it
                    viewModel.bufferSizeGb = it.toFloat()
                },
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Navigation")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Auto-open last station", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Skip station list and go directly to the last played station on launch",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                var rememberChecked by remember { mutableStateOf(viewModel.rememberLastGroup) }
                Switch(
                    checked = rememberChecked,
                    onCheckedChange = {
                        rememberChecked = it
                        viewModel.rememberLastGroup = it
                    },
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SectionHeader("Library")
            var showRebuildDialog by remember { mutableStateOf(false) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Rebuild deletes the local track index and all downloaded files, then " +
                        "re-syncs the full chat history on the next station open - including " +
                        "audio sent as file attachments that older versions missed. " +
                        "Nothing on Telegram is affected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = {
                        viewModel.loadStations()
                        showRebuildDialog = true
                    },
                    enabled = !viewModel.rebuildDone,
                ) {
                    Text(if (viewModel.rebuildDone) "Library cleared · reopen a station" else "Rebuild library")
                }
            }
            if (showRebuildDialog) {
                AlertDialog(
                    onDismissRequest = { showRebuildDialog = false },
                    title = { Text("Rebuild which station?") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "Downloaded tracks of the chosen station are deleted and its " +
                                    "list re-fetched from Telegram on the next open.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            viewModel.stations.forEach { station ->
                                TextButton(onClick = {
                                    showRebuildDialog = false
                                    viewModel.rebuildLibrary(station.chatId)
                                }) { Text(station.station) }
                            }
                            HorizontalDivider()
                            TextButton(onClick = {
                                showRebuildDialog = false
                                viewModel.rebuildLibrary(null)
                            }) { Text("All stations") }
                        }
                    },
                    confirmButton = {},
                    dismissButton = {
                        TextButton(onClick = { showRebuildDialog = false }) { Text("Cancel") }
                    },
                )
            }
        }
    }
}

// Telegram channel/group avatar for the announce-target dropdown, mirroring the station list's
// ChatAvatar at dropdown size: the inline minithumbnail (ships with the chat, no download) shows
// instantly; a LaunchedEffect swaps in the crisp downloaded avatar when it lands. Falls back to a
// generic icon when the chat has no photo or nothing decodes. [photoLoader] caches in the VM.
@Composable
private fun NotifyChatAvatar(chat: TelegramChat, photoLoader: suspend (TelegramChat) -> String?) {
    val placeholder = remember(chat.photo) {
        chat.photo?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }
    var crisp by remember(chat.id) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(chat.id, chat.photoFileId) {
        if (chat.photoFileId == null) return@LaunchedEffect
        val path = photoLoader(chat) ?: return@LaunchedEffect
        crisp = withContext(Dispatchers.IO) {
            BitmapFactory.decodeFile(path)?.asImageBitmap()
        }
    }
    val avatarModifier = Modifier.size(28.dp).clip(CircleShape)
    val shown = crisp ?: placeholder
    if (shown != null) {
        Image(
            bitmap = shown,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = avatarModifier,
        )
    } else {
        Icon(
            Icons.Default.Groups,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = avatarModifier.background(MaterialTheme.colorScheme.surfaceVariant),
        )
    }
}

// Section label. Carries its own 16dp inset because the scroll container supplies none - every
// row self-pads, matching QuantumCast, which keeps the dividers full-bleed in both apps.
@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

// A section label with a small (i) that reveals the full explanation in a dialog, so the
// verbose "why" no longer takes 2–3 permanent lines under every setting (user request).
@Composable
private fun LabelWithInfo(title: String, info: String, modifier: Modifier = Modifier) {
    var showInfo by remember { mutableStateOf(false) }
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
        IconButton(onClick = { showInfo = true }, modifier = Modifier.size(28.dp)) {
            Icon(
                Icons.Outlined.Info,
                contentDescription = "About $title",
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (showInfo) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(title) },
            text = { Text(info, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { TextButton(onClick = { showInfo = false }) { Text("Got it") } },
        )
    }
}

// Free-text name field under a LabelWithInfo. A name needs width, so the field is
// full-width below the label (not a narrow island); it commits via the trailing check
// only when changed, so we don't re-advertise NSD on every keystroke. Placeholder shows
// the device-name fallback used when left blank.
@Composable
private fun ServerNameRow(
    title: String,
    info: String,
    value: String,
    placeholder: String,
    onCommit: (String) -> Unit,
) {
    var text by remember(value) { mutableStateOf(value) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        LabelWithInfo(title, info)
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(placeholder) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            trailingIcon = {
                if (text.trim() != value) {
                    IconButton(onClick = { onCommit(text) }) {
                        Icon(Icons.Default.Check, "Save", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            },
        )
    }
}

// Compact [ − ] value [ + ] stepper (ported from QC's SettingsScreen); the value is
// tappable for precise entry via StepperInputDialog. Guards keep it inside [range].
@Composable
private fun IntStepperRow(
    title: String,
    info: String,
    unit: String?,
    value: Int,
    range: IntRange,
    step: Int,
    onValueChange: (Int) -> Unit,
) {
    var showInput by remember { mutableStateOf(false) }
    if (showInput) {
        StepperInputDialog(
            label = title,
            current = value,
            range = range,
            onDismiss = { showInput = false },
            onConfirm = {
                onValueChange(it)
                showInput = false
            },
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LabelWithInfo(title, info, modifier = Modifier.weight(1f))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutlinedIconButton(
                onClick = { if (value - step >= range.first) onValueChange(value - step) },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(Icons.Default.Remove, "Decrease", modifier = Modifier.size(16.dp))
            }
            Text(
                text = if (unit != null) "$value $unit" else "$value",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .widthIn(min = 44.dp)
                    .clickable { showInput = true },
            )
            OutlinedIconButton(
                onClick = { if (value + step <= range.last) onValueChange(value + step) },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(Icons.Default.Add, "Increase", modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun StepperInputDialog(
    label: String,
    current: Int,
    range: IntRange,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var text by remember { mutableStateOf(current.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(label) },
        text = {
            OutlinedTextField(
                value = text,
                // A leading minus only where the range goes below zero (lyrics timing).
                onValueChange = {
                    text = it.filterIndexed { i, c -> c.isDigit() || (c == '-' && i == 0 && range.first < 0) }.take(6)
                },
                label = { Text("${range.first}–${range.last}") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                text.toIntOrNull()?.coerceIn(range)?.let { onConfirm(it) } ?: onDismiss()
            }) { Text("Set") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
