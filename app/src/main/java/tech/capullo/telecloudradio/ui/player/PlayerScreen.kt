@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package tech.capullo.telecloudradio.ui.player

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.MarqueeAnimationMode
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MultilineChart
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.AddReaction
import androidx.compose.material.icons.outlined.Analytics
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tech.capullo.audio.calibration.CalibrationState
import tech.capullo.audio.calibration.levelReport
import tech.capullo.audio.player.DeviceSilence
import tech.capullo.audio.snapcast.Snapclient
import tech.capullo.audio.snapcast.firstArtist
import tech.capullo.audio.snapcast.isLocal
import tech.capullo.audio.tunnel.TunnelManager.TunnelState
import tech.capullo.audio.ui.DeviceSilenceText
import tech.capullo.audio.ui.PublicLinkState
import tech.capullo.audio.ui.SnapcastControlSheet
import tech.capullo.audio.ui.calibrationStatusText
import tech.capullo.audio.ui.lyrics.LyricsCard
import tech.capullo.audio.ui.lyrics.LyricsCardSpace
import tech.capullo.audio.ui.lyrics.LyricsSheet
import tech.capullo.audio.ui.lyrics.LyricsTab
import tech.capullo.audio.ui.lyrics.LyricsTabSpace
import tech.capullo.telecloudradio.LISTEN_IN_CHAT_ID
import tech.capullo.telecloudradio.data.db.AudioAnalysisEntity
import tech.capullo.telecloudradio.data.db.MediaMessageEntity
import tech.capullo.telecloudradio.player.AudioMetadata
import tech.capullo.telecloudradio.snapcast.SnapcastManager
import tech.capullo.telecloudradio.ui.snapcast.SnapcastViewModel
import tech.capullo.telecloudradio.util.PerfTrace
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    chatId: Long,
    chatTitle: String,
    onSettings: () -> Unit,
    onBack: () -> Unit,
    // Activity-scoped (NOT the default nav-entry scope): this VM owns the playback command
    // handler (activeTrackRepository.command → next/prev) + the playlist + the MediaController.
    // Scoping it to the entry meant back-navigation destroyed it, which both wiped the MiniPlayer
    // and left the MiniPlayer/notification skip buttons with no listener. Activity scope keeps the
    // one playback session alive across navigation for the whole app session. (Only PlayerViewModel
    // needs to survive; snapViewModel stays entry-scoped - it's a thin pass-through to the singleton
    // SnapcastManager.)
    viewModel: PlayerViewModel = hiltViewModel(
        viewModelStoreOwner = LocalActivity.current as ComponentActivity,
    ),
    snapViewModel: SnapcastViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snapState by snapViewModel.state.collectAsStateWithLifecycle()
    val silence by snapViewModel.silence.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    // Listen-in (this device joined another server): render the remote stream's
    // now-playing instead of a Telegram station, and never start local playback.
    val listenIn = chatId == LISTEN_IN_CHAT_ID || snapState.isListening

    var showSnapSheet by remember { mutableStateOf(false) }
    // Public-link (tunnel) state: forwarded to the snapcast sheet's QR dialog (Cloudflare chip).
    val tunnelState by snapViewModel.tunnelState.collectAsStateWithLifecycle()
    val calibration by snapViewModel.calibrationState.collectAsStateWithLifecycle()
    val calibrationOffered by snapViewModel.calibrationOffered.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // The calibration records the room: the permission is asked for at the button, and the run
    // starts by itself once it is granted.
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) snapViewModel.startCalibration()
    }
    // Blur the screen content behind the snapcast sheet, matching the web player's
    // `backdrop-filter: blur` overlay (the sheet is a separate window and stays sharp;
    // it darkens the backdrop via its own scrim).
    val snapBackdropBlur by animateDpAsState(
        targetValue = if (showSnapSheet) 12.dp else 0.dp,
        label = "snapBackdropBlur",
    )
    if (showSnapSheet) {
        SnapcastControlSheet(
            groups = snapState.groups,
            snapclientChannel = snapState.snapclientChannel,
            // Sheet passes (clientId, muted, percent); VM takes (clientId, percent, muted)
            onClientVolumeChange = { clientId, muted, percent ->
                snapViewModel.setClientVolume(clientId, percent, muted)
            },
            onClientLatencyChange = snapViewModel::setClientLatency,
            onSetChannel = snapViewModel::setLocalChannel,
            onChangeClientChannel = snapViewModel::changeClientChannel,
            isBroadcaster = !snapState.isListening,
            isStreamLocked = snapState.isStreamLocked,
            onToggleStreamLock = snapViewModel::toggleStreamLock,
            localClientId = snapViewModel.localClientId,
            onResetSelf = snapViewModel::resetSelf,
            onResetAll = snapViewModel::resetAll,
            // The broadcaster runs it; a listening phone asks its broadcaster, while that one
            // takes requests. Before the first track plays this phone is neither: no button.
            onCalibrateSync = when {
                snapState.isBroadcasting -> {
                    {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            snapViewModel.startCalibration()
                        } else {
                            micPermission.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                }
                snapState.isListening && calibrationOffered -> snapViewModel::askToCalibrate
                else -> null
            },
            calibrationRunning = calibration is CalibrationState.Running,
            onStartFresh = (snapViewModel::startFreshCalibration)
                .takeIf { snapState.isBroadcasting },
            calibrationStatus = calibrationStatusText(calibration),
            levelReport = calibration.levelReport,
            httpPort = snapState.broadcastHttpPort,
            publicLink = tunnelState.toPublicLinkState(),
            onSetPublicLink = (snapViewModel::setPublicLink).takeIf { snapState.isBroadcasting },
            onDismiss = { showSnapSheet = false },
        )
    }

    if (listenIn) {
        Box(Modifier.fillMaxSize().blur(snapBackdropBlur)) {
            ListenInPlayer(
                state = snapState,
                silence = silence,
                fallbackTitle = chatTitle,
                localClientId = snapViewModel.localClientId,
                onBack = onBack,
                onControl = snapViewModel::streamControl,
                onOpenClients = { showSnapSheet = true },
                onLeave = {
                    snapViewModel.disconnect()
                    onBack()
                },
            )
        }
        return
    }

    LaunchedEffect(chatId) { viewModel.loadAndPlay(chatId, chatTitle) }
    LaunchedEffect(Unit) {
        viewModel.downloadToast.collect { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    // Listen-in returned above: a station heard from another server has no local track to look
    // lyrics up for. The card or the slim tab below the controls opens all lyrics in a drawer,
    // which stays open from one track with lyrics to the next and closes when a track without
    // lyrics comes on.
    val lyrics by viewModel.lyrics.collectAsStateWithLifecycle()
    val lyricsCard by viewModel.lyricsCard.collectAsStateWithLifecycle()
    val lyricsOffsetMs by viewModel.lyricsOffsetMs.collectAsStateWithLifecycle()
    var lyricsOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(lyrics) { if (lyrics == PlayerLyrics.None) lyricsOpen = false }
    LaunchedEffect(Unit) { viewModel.retryFailedLyrics() }
    if (lyricsOpen && lyrics != PlayerLyrics.None) {
        val shown = lyrics as? PlayerLyrics.Shown
        LyricsSheet(
            lyrics = shown?.lyrics,
            songTitle = uiState.track?.shownTitle().orEmpty(),
            positionState = viewModel.positionState,
            offsetMs = lyricsOffsetMs,
            songOffsetMs = shown?.offsetMs ?: 0L,
            onSeek = viewModel::seekTo,
            onNudge = viewModel::nudgeLyrics,
            onDismiss = { lyricsOpen = false },
        )
    }

    Scaffold(
        modifier = Modifier.blur(snapBackdropBlur),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Text(
                        chatTitle,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(animationMode = MarqueeAnimationMode.Immediately),
                    )
                },
                actions = {
                    IconButton(onClick = viewModel::toggleSleepTimer) {
                        if (uiState.sleepTimerActive) {
                            SleepTimerCountdown(viewModel.sleepTimerSecondsRemaining)
                        } else {
                            Icon(
                                Icons.Default.Snooze,
                                contentDescription = "Sleep timer",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    IconButton(onClick = onSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
    ) { padding ->
        // Only the top: the lyrics slot at the bottom of PortraitPlayer deals with the navigation
        // bar itself (the slim tab reaches the window's edge).
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = padding.calculateTopPadding()),
        ) {
            if (uiState.isOffline) OfflineBanner()
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    uiState.isLoading && uiState.track == null -> CircularProgressIndicator()
                    uiState.error != null && uiState.track == null -> Text(
                        text = uiState.error!!,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(32.dp),
                    )
                    uiState.track != null -> {
                        val others = remember(snapState.groups) {
                            snapState.groups.sumOf { g ->
                                g.clients.count { it.connected && !it.isLocal(snapViewModel.localClientId) }
                            }
                        }
                        val anyConnected = remember(snapState.groups) {
                            snapState.groups.any { g -> g.clients.any { it.connected } }
                        }
                        PortraitPlayer(
                            state = uiState,
                            silence = silence,
                            viewModel = viewModel,
                            connectedOthers = others,
                            anyConnected = anyConnected,
                            onOpenClients = { showSnapSheet = true },
                            lyrics = lyrics,
                            lyricsCard = lyricsCard,
                            lyricsOffsetMs = lyricsOffsetMs,
                            onOpenLyrics = { lyricsOpen = true },
                        )
                    }
                }
            }
        }
    }

    if (uiState.showQueue) {
        // Gestures stay enabled so the M3 drag handle (lip) can drag the sheet down to
        // dismiss it; QueueSheet's content is gesture-shielded so the track lists can
        // never drag or dismiss the sheet themselves (the original reason gestures were
        // disabled entirely). The X button and tapping the lip also close it.
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = viewModel::toggleQueue,
            sheetState = sheetState,
        ) {
            QueueSheet(
                queue = uiState.displayPlaylist,
                library = uiState.unfilteredPlaylist,
                appliedFilters = uiState.queueFilters,
                currentIndex = uiState.currentIndex,
                isOffline = uiState.isOffline,
                playOrder = uiState.playOrder,
                onCycleOrder = viewModel::cyclePlayOrder,
                onApply = viewModel::setQueueFilters,
                onPlayAt = { index ->
                    viewModel.playAt(index)
                    viewModel.toggleQueue()
                },
                onQueueRemove = viewModel::removeFromQueue,
                onQueuePlayNext = viewModel::queuePlayNext,
                onQueueMove = viewModel::moveInQueue,
                onLibPlayNow = { track ->
                    viewModel.playNow(track)
                    viewModel.toggleQueue()
                },
                onLibPlayNext = viewModel::playNext,
                onLibAddToQueue = viewModel::addToQueue,
                onClose = viewModel::toggleQueue,
            )
        }
    }

    if (uiState.showReactions) {
        ModalBottomSheet(
            onDismissRequest = viewModel::toggleReactions,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            ReactionsSheet(
                info = uiState.reactionsInfo,
                isLoading = uiState.reactionsLoading,
                onReact = viewModel::setReaction,
            )
        }
    }

    if (uiState.showStats) {
        ModalBottomSheet(
            onDismissRequest = viewModel::toggleStats,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            // LazyColumn integrates with ModalBottomSheet's nested scroll properly;
            // Column+verticalScroll fights the sheet's gesture handling.
            LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
                item {
                    StatsSheet(
                        track = uiState.track,
                        audioMeta = uiState.audioMeta,
                        analysis = uiState.audioAnalysis,
                        isAnalyzing = uiState.isAnalyzing,
                    )
                }
            }
        }
    }
}

// Collected here (leaf) rather than at the PlayerScreen root so the 1 s countdown
// doesn't recompose the whole screen.
@Composable
private fun SleepTimerCountdown(secondsState: StateFlow<Int>) {
    val remaining by secondsState.collectAsStateWithLifecycle()
    val m = remaining / 60
    val s = remaining % 60
    Text(
        // Match QC's countdown format (m:ss, or "Ns" under a minute);
        // 0 remaining = countdown done, finishing the current track ("zZ").
        text = when {
            remaining <= 0 -> "zZ"
            m > 0 -> "$m:${s.toString().padStart(2, '0')}"
            else -> "${s}s"
        },
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun OfflineBanner() {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.WifiOff,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                "Offline · showing local tracks only",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
private fun PortraitPlayer(
    state: PlayerUiState,
    silence: DeviceSilence.Status,
    viewModel: PlayerViewModel,
    connectedOthers: Int,
    anyConnected: Boolean,
    onOpenClients: () -> Unit,
    lyrics: PlayerLyrics,
    lyricsCard: Boolean,
    lyricsOffsetMs: Long,
    onOpenLyrics: () -> Unit,
) {
    // Fit-to-space layout. The art is the SOLE weight holder; the track info and the transport
    // (seek + controls + secondary row) are fixed, non-weighted siblings, so the layout hands the
    // art exactly the space left after them - at any font scale or metadata density, with no magic
    // reserve constant. The art is a square capped at the screen width: full-width when it fits,
    // shrinking only when the screen genuinely can't fit full art + info + transport. It can never
    // overlap or squeeze them (that squeeze was the bug). BottomCenter keeps the art hugging the
    // info below; any slack on a tall screen sits above the art.
    Column(
        modifier = Modifier
            .fillMaxSize()
            // The slim tab pads itself for the navigation bar; the card ends above the bar.
            .then(if (lyricsCard) Modifier.navigationBarsPadding().padding(bottom = 8.dp) else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            AlbumArtDisplay(
                albumArt = state.albumArt,
                modifier = Modifier.size(minOf(maxWidth, maxHeight)).artGestures(viewModel),
            )
        }
        Spacer(Modifier.height(16.dp))
        state.track?.let {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 28.dp),
            ) {
                TrackInfo(track = it, audioMeta = state.audioMeta)
                SilentHereLine(silence)
            }
        }
        Spacer(Modifier.height(16.dp))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(horizontal = 28.dp),
        ) {
            SeekBar(state = state, positionState = viewModel.positionState, onSeek = viewModel::seekTo)
            ControlBar(state = state, viewModel = viewModel)
            // Secondary row: Multiroom (under the order button) · track actions · Playlist (under
            // repeat). The multiroom and queue buttons are equal-width IconButtons on the outside,
            // so the react/download/stats group between them stays optically centered.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onOpenClients) {
                    MultiroomIcon(
                        connectedOthers = connectedOthers,
                        anyConnected = anyConnected,
                        isListening = false,
                    )
                }
                Row(
                    modifier = Modifier.weight(1f, fill = false),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ReactionButton(
                        summary = state.track?.reactions,
                        onClick = viewModel::toggleReactions,
                    )
                    IconButton(onClick = viewModel::downloadCurrentTrack) {
                        Icon(
                            Icons.Default.Download,
                            contentDescription = "Download",
                            modifier = Modifier.size(22.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = viewModel::toggleStats) {
                        Icon(
                            Icons.Default.Equalizer,
                            contentDescription = "Stats for nerds",
                            modifier = Modifier.size(22.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = viewModel::toggleQueue) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue")
                }
            }
        }

        // The lyrics slot keeps its room for a track without lyrics, so the controls stay where
        // they are from one track to the next.
        val tabSlot = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)
        val cardSlot = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)
        when {
            lyricsCard -> if (lyrics == PlayerLyrics.None) {
                LyricsCardSpace(cardSlot)
            } else {
                LyricsCard(
                    lyrics = (lyrics as? PlayerLyrics.Shown)?.lyrics,
                    positionState = viewModel.positionState,
                    offsetMs = lyricsOffsetMs,
                    onOpen = onOpenLyrics,
                    onSwitch = viewModel::toggleLyricsCard,
                    modifier = cardSlot,
                )
            }
            lyrics is PlayerLyrics.Shown -> LyricsTab(
                onOpen = onOpenLyrics,
                onSwitch = viewModel::toggleLyricsCard,
                modifier = tabSlot,
            )
            else -> LyricsTabSpace(tabSlot)
        }
    }
}

// Silent on this device after a disconnect: says why the button shows Play while the broadcast
// plays for the others. Nothing otherwise.
@Composable
private fun SilentHereLine(silence: DeviceSilence.Status) {
    if (!silence.silentHere) return
    Text(
        text = DeviceSilenceText.silentLine(silence.cause),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
}

// QuantumCast's clients icon: surround-sound glyph; the count of OTHER connected
// clients (self excluded) sits in its center in place of the dot, alone = plain
// surround-sound. Tint keys on any connection so it stays lit while solo.
@Composable
private fun MultiroomIcon(
    connectedOthers: Int,
    anyConnected: Boolean,
    isListening: Boolean,
) {
    val tint = when {
        !anyConnected -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
        isListening -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    if (connectedOthers > 0) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                painterResource(tech.capullo.telecloudradio.R.drawable.ic_surround_sound_nodot),
                contentDescription = "Multiroom · $connectedOthers connected",
                tint = tint,
            )
            Text(
                text = if (connectedOthers > 99) "99" else "$connectedOthers",
                color = tint,
                fontSize = 8.sp,
                lineHeight = 8.sp,
                fontWeight = FontWeight.Black,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    } else {
        Icon(
            Icons.Default.SurroundSound,
            contentDescription = "Multiroom",
            tint = tint,
        )
    }
}

// Now-playing when this device has joined another server (snapclient). Metadata,
// art and transport all come from the remote stream via SnapcastManager.state;
// transport buttons drive Stream.Control on the remote.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListenInPlayer(
    state: SnapcastManager.SnapcastState,
    silence: DeviceSilence.Status,
    fallbackTitle: String,
    localClientId: String,
    onBack: () -> Unit,
    onControl: (String) -> Unit,
    onOpenClients: () -> Unit,
    onLeave: () -> Unit,
) {
    val meta = state.remoteProps?.metadata
    val title = meta?.title?.takeIf { it.isNotBlank() } ?: meta?.station?.takeIf { it.isNotBlank() }
    val artist = meta?.firstArtist().orEmpty()
    val station = meta?.station.orEmpty()
    val props = state.remoteProps
    // While this phone is silent after a disconnect the button shows Play: the broadcast plays for
    // the others, and the press brings the sound back here (SnapcastManager.sendStreamControl).
    val isPlaying = props?.playbackStatus == "playing" && !silence.silentHere
    val others = state.groups.sumOf { g -> g.clients.count { it.connected && !it.isLocal(localClientId) } }
    val anyConnected = state.groups.any { g -> g.clients.any { it.connected } }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    // Empty brand-style title (parity with the web player header)
                    Text(
                        state.listenHost,
                        maxLines = 1,
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                actions = {
                    IconButton(onClick = onOpenClients) {
                        MultiroomIcon(connectedOthers = others, anyConnected = anyConnected, isListening = true)
                    }
                    TextButton(onClick = onLeave) { Text("Leave") }
                },
            )
        },
    ) { padding ->
        // Same fit-to-space layout as PortraitPlayer: transport is a fixed sibling (never
        // squeezed), art+info share the flexible region above, art sized by available space
        // so buttons appearing/disappearing (canGoNext/canPlay toggling) never shifts it.
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BoxWithConstraints(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.BottomCenter,
            ) {
                val artSide = minOf(maxWidth, maxHeight)
                AlbumArtDisplay(
                    albumArt = state.remoteArt,
                    modifier = Modifier
                        .size(artSide)
                        .pointerInput(props?.canGoNext, props?.canGoPrevious) {
                            var totalDrag = 0f
                            detectHorizontalDragGestures(
                                onDragStart = { totalDrag = 0f },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    totalDrag += dragAmount
                                },
                                onDragEnd = {
                                    val threshold = 90.dp.toPx()
                                    when {
                                        totalDrag <= -threshold && props?.canGoNext == true -> onControl("next")
                                        totalDrag >= threshold && props?.canGoPrevious == true -> onControl("previous")
                                    }
                                },
                            )
                        },
                )
            }
            Spacer(Modifier.height(16.dp))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 28.dp),
            ) {
                Text(
                    text = title ?: "-",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    modifier = Modifier.basicMarquee(animationMode = MarqueeAnimationMode.Immediately),
                )
                if (artist.isNotBlank()) {
                    Text(
                        text = artist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee(animationMode = MarqueeAnimationMode.Immediately),
                    )
                }
                if (station.isNotBlank() && station != title) {
                    Text(
                        text = station,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.outline,
                        maxLines = 1,
                    )
                }
                Text(
                    text = when (state.listenState) {
                        Snapclient.ConnectionState.CONNECTED -> "Listening to ${state.listenHost}"
                        Snapclient.ConnectionState.STARTING -> "Connecting to ${state.listenHost}…"
                        Snapclient.ConnectionState.ERROR -> "Connection error"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SilentHereLine(silence)
            }
            Spacer(Modifier.height(16.dp))
            // Transport pinned to the bottom, shown only when the remote stream allows
            // it (hidden when the broadcaster has locked control - mirrors the web now-playing).
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
            ) {
                if (props?.canGoPrevious == true) {
                    IconButton(onClick = { onControl("previous") }, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(40.dp))
                    }
                }
                // Never hidden while silent here: the press only brings the sound back on this
                // phone, which a locked stream allows.
                if (props?.canPlay == true || props?.canPause == true || silence.silentHere) {
                    FilledIconButton(
                        onClick = { onControl(if (isPlaying) "pause" else "play") },
                        modifier = Modifier.size(68.dp),
                    ) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
                if (props?.canGoNext == true) {
                    IconButton(onClick = { onControl("next") }, modifier = Modifier.size(56.dp)) {
                        Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(40.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBar(state: PlayerUiState, positionState: StateFlow<Long>, onSeek: (Long) -> Unit) {
    val durationMs = when {
        state.trackDuration > 0L -> state.trackDuration
        (state.track?.duration ?: 0) > 0 -> state.track!!.duration!! * 1000L
        else -> 0L
    }
    // Collected here (leaf) rather than at the screen root so the 500 ms ticker only
    // recomposes the seek bar.
    val position by positionState.collectAsStateWithLifecycle()
    // Track the drag locally so the thumb doesn't fight the 500ms position ticker
    var dragValue by remember { mutableStateOf<Float?>(null) }
    val shownMs = (dragValue ?: position.coerceIn(0L, durationMs).toFloat()).toLong()
    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = dragValue ?: position.coerceIn(0L, durationMs).toFloat(),
            onValueChange = { dragValue = it },
            onValueChangeFinished = {
                dragValue?.let { onSeek(it.toLong()) }
                dragValue = null
            },
            valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
            enabled = durationMs > 0L && !state.isLoading,
            thumb = {
                // Slim pill thumb instead of the default fat handle
                Box(
                    Modifier
                        .size(width = 4.dp, height = 18.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.primary),
                )
            },
            track = { sliderState ->
                SliderDefaults.Track(
                    sliderState = sliderState,
                    modifier = Modifier.height(3.dp),
                    thumbTrackGapSize = 0.dp,
                    trackInsideCornerSize = 0.dp,
                    drawStopIndicator = null,
                )
            },
            modifier = Modifier.fillMaxWidth().height(24.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                formatDuration((shownMs / 1000).toInt()),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "-" + formatDuration(((durationMs - shownMs) / 1000).toInt().coerceAtLeast(0)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ControlBar(state: PlayerUiState, viewModel: PlayerViewModel) {
    // Single row: [order] [prev] [play/pause] [next] [repeat]
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        // 3-mode order cycle: ↓ newest · ↑ oldest · 🔀 shuffled
        IconButton(onClick = viewModel::cyclePlayOrder) {
            val (icon, desc) = when (state.playOrder) {
                PlayOrder.NEWEST_FIRST -> Pair(Icons.Default.ArrowDownward, "Newest first")
                PlayOrder.OLDEST_FIRST -> Pair(Icons.Default.ArrowUpward, "Oldest first")
                PlayOrder.SHUFFLED -> Pair(Icons.Default.Shuffle, "Shuffled")
            }
            Icon(
                icon,
                contentDescription = desc,
                modifier = Modifier.size(26.dp),
                tint = if (state.playOrder != PlayOrder.NEWEST_FIRST) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
        IconButton(
            onClick = viewModel::prevTrack,
            enabled = !state.isLoading,
            modifier = Modifier.size(56.dp),
        ) {
            Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(40.dp))
        }
        // Play/pause keeps controlling the audible track while another one loads;
        // the load is indicated by a ring around the button, not by replacing it.
        Box(contentAlignment = Alignment.Center) {
            FilledIconButton(
                onClick = { viewModel.togglePlayPause() },
                modifier = Modifier.size(68.dp),
            ) {
                Icon(
                    if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(40.dp),
                )
            }
            // Ring only when the track must fully download before it can play (Telegram has no
            // streaming) - determinate, so it fills and lands on full. Cached skips prepare almost
            // instantly and show no ring, so the button no longer flashes a meaningless spinner.
            ActiveDownloadRing(viewModel.activeDownloadProgress)
        }
        IconButton(
            onClick = viewModel::nextTrack,
            enabled = !state.isLoading && state.nextTrackReady,
            modifier = Modifier.size(56.dp),
        ) {
            // Only surface the next-track download once the current track is actually playing -
            // otherwise the Next button flickers between icon and ring during the initial load/
            // prefetch churn (the "loading for next song" jumpiness).
            NextDownloadContent(
                progressState = viewModel.nextDownloadProgress,
                showProgress = state.isPlaying && !state.nextTrackReady,
            )
        }
        IconButton(onClick = viewModel::cycleRepeatMode) {
            Icon(
                if (state.repeatMode == Player.REPEAT_MODE_ONE) {
                    Icons.Default.RepeatOne
                } else {
                    Icons.Default.Repeat
                },
                contentDescription = "Repeat",
                modifier = Modifier.size(26.dp),
                tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.primary
                },
            )
        }
    }
}

// Collected here (leaf) so TDLib progress ticks only recompose the ring, not the control bar.
@Composable
private fun ActiveDownloadRing(progressState: StateFlow<Float?>) {
    val progress by progressState.collectAsStateWithLifecycle()
    val p = progress
    if (p != null) {
        CircularProgressIndicator(
            progress = { p },
            modifier = Modifier.size(76.dp),
            strokeWidth = 2.dp,
        )
    }
}

// Collected here (leaf) so TDLib progress ticks only recompose the ring, not the control bar.
@Composable
private fun NextDownloadContent(progressState: StateFlow<Float?>, showProgress: Boolean) {
    val progress by progressState.collectAsStateWithLifecycle()
    val p = progress
    if (showProgress && p != null) {
        // Next track still downloading - show its progress instead of the icon
        CircularProgressIndicator(
            progress = { p },
            modifier = Modifier.size(32.dp),
            strokeWidth = 3.dp,
        )
    } else {
        Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(40.dp))
    }
}

/**
 * A drag this far across the album art counts as a swipe. capullo-audio-ui uses the same distance
 * for the swipe up on the lyrics card and tab (`SWIPE_UP_THRESHOLD` in its `LyricsViews.kt`), so
 * that every swipe on the player needs the same travel; change the two together.
 */
private val ART_SWIPE_THRESHOLD = 90.dp

// Tap = play/pause · swipe left = next · swipe right = previous
private fun Modifier.artGestures(viewModel: PlayerViewModel): Modifier = this
    .pointerInput(Unit) {
        detectTapGestures(onTap = { viewModel.togglePlayPause() })
    }
    .pointerInput(Unit) {
        val threshold = ART_SWIPE_THRESHOLD.toPx()
        var totalDrag = 0f
        detectHorizontalDragGestures(
            onDragStart = { totalDrag = 0f },
            onHorizontalDrag = { change, dragAmount ->
                change.consume()
                totalDrag += dragAmount
            },
            onDragEnd = {
                when {
                    totalDrag <= -threshold -> viewModel.nextTrack()
                    totalDrag >= threshold -> viewModel.prevTrack()
                }
            },
        )
    }

@Composable
private fun AlbumArtDisplay(albumArt: ByteArray?, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (albumArt != null) {
            val bitmap = remember(albumArt) {
                BitmapFactory.decodeByteArray(albumArt, 0, albumArt.size)?.asImageBitmap()
            }
            if (bitmap != null) {
                Image(bitmap = bitmap, contentDescription = "Album art", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text("♪", style = MaterialTheme.typography.displayLarge)
            }
        } else {
            Text("♪", style = MaterialTheme.typography.displayLarge)
        }
    }
}

// Pure text: title · artist · uploader/date · codec line. The react/download/stats controls
// that used to be threaded between these lines (as 16-20dp targets, under half the 48dp
// minimum) now live in the action row at the bottom of PortraitPlayer, which leaves this block
// two rows shorter - and the art, being the layout's sole weight holder, takes back the space.
@Composable
private fun TrackInfo(track: MediaMessageEntity, audioMeta: AudioMetadata?) {
    val title = track.shownTitle()
    val artist = track.performer
    val uploader = extractUploader(track.caption) ?: extractUploaderFromFilename(track.fileName)
    val dateStr = formatTelegramDate(track.date)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            modifier = Modifier.basicMarquee(animationMode = MarqueeAnimationMode.Immediately),
        )
        if (!artist.isNullOrBlank()) {
            Text(
                text = artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.basicMarquee(animationMode = MarqueeAnimationMode.Immediately),
            )
        }
        val uploaderLine = listOfNotNull(uploader, dateStr).joinToString(" · ")
        if (uploaderLine.isNotBlank()) {
            Text(
                text = uploaderLine,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.basicMarquee(animationMode = MarqueeAnimationMode.Immediately),
            )
        }
        audioMeta?.let { meta ->
            val parts = listOfNotNull(
                meta.codec,
                meta.bitrateKbps?.let { "$it kbps" },
                meta.sampleRateHz?.let { "${"%.1f".format(it / 1000f)} kHz" },
                meta.bitDepth?.let { "$it-bit" },
            )
            if (parts.isNotEmpty()) {
                Text(
                    text = parts.joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The name the player shows for a track: its title tag, else its file name. */
private fun MediaMessageEntity.shownTitle(): String = title ?: fileName ?: "Unknown"

// React control for the action row. With no reactions yet it's a plain icon button; once the
// track carries a summary ("👍3 ❤2") it widens into a pill showing it, so the count stays on
// the player without needing its own metadata line. Either shape keeps a >=48dp touch target.
@Composable
private fun ReactionButton(summary: String?, onClick: () -> Unit) {
    if (summary.isNullOrBlank()) {
        IconButton(onClick = onClick) {
            Icon(
                Icons.Outlined.AddReaction,
                contentDescription = "React",
                modifier = Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .widthIn(max = 140.dp)
                    .padding(horizontal = 12.dp),
            ) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    Icons.Outlined.AddReaction,
                    contentDescription = "React",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// Fallback picker when the chat doesn't report its available reactions
private val defaultReactionEmoji = listOf(
    "👍", "👎", "❤", "🔥", "🥰", "👏", "😁", "🤔", "🤯", "😱", "🎉", "🤩", "🙏", "👌", "😢", "💯",
)

@Composable
private fun ReactionsSheet(
    info: tech.capullo.source.telegram.data.telegram.MessageReactionsInfo?,
    isLoading: Boolean,
    onReact: (String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Reactions", style = MaterialTheme.typography.titleMedium)
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            }
        }

        val emoji = info?.available?.takeIf { it.isNotEmpty() } ?: defaultReactionEmoji
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            emoji.forEach { e ->
                val isOwn = info?.ownEmoji == e
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (isOwn) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    modifier = Modifier.clip(RoundedCornerShape(20.dp))
                        .clickable(enabled = !isLoading) { onReact(e) },
                ) {
                    Text(
                        e,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }
        info?.ownEmoji?.let {
            Text(
                "Your reaction: $it · tap it again to remove",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        HorizontalDivider()

        when {
            info == null && isLoading -> {}
            info?.reactors?.isNotEmpty() == true -> {
                Text("Who reacted", style = MaterialTheme.typography.titleSmall)
                info.reactors.forEach { r ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    ) {
                        Text(r.emoji, style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (r.isSelf) "${r.name} (you)" else r.name,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            info?.summary != null && info.canListReactors.not() ->
                Text(
                    "Reaction authors aren't available here (anonymous in channels)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            info != null ->
                Text(
                    "No reactions yet - be the first",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QueueSheet(
    queue: List<MediaMessageEntity>,
    library: List<MediaMessageEntity>,
    appliedFilters: QueueFilters,
    currentIndex: Int,
    isOffline: Boolean,
    playOrder: PlayOrder,
    onCycleOrder: () -> Unit,
    onApply: (QueueFilters) -> Unit,
    onPlayAt: (Int) -> Unit,
    onQueueRemove: (Int) -> Unit,
    onQueuePlayNext: (Int) -> Unit,
    onQueueMove: (Int, Int) -> Unit,
    onLibPlayNow: (MediaMessageEntity) -> Unit,
    onLibPlayNext: (MediaMessageEntity) -> Unit,
    onLibAddToQueue: (MediaMessageEntity) -> Unit,
    onClose: () -> Unit,
) {
    var tab by remember { mutableStateOf(0) }
    // Library filter options derived at sheet scope (not inside LibraryTab) so they survive
    // Queue↔Library tab switches - LibraryTab leaves composition on switch and would recompute
    // all three on every visit.
    val uploaderOptions = remember(library) {
        PerfTrace.section("Sheet.uploaderOptions") { library.mapNotNull(::uploaderKey).distinct() }
    }
    val dateOptions = remember(library) {
        PerfTrace.section("Sheet.dateOptions") {
            datePresets + library.mapNotNull { monthKey(it.date) }.distinct()
        }
    }
    val extOptions = remember(library) {
        PerfTrace.section("Sheet.extOptions") { library.mapNotNull(::extensionKey).distinct().sorted() }
    }
    // Gesture shield: ModalBottomSheet's drag handling sits on the whole sheet Surface,
    // so without this, drags anywhere in the content (e.g. pulling the track list down
    // at its top) would drag or dismiss the sheet. The no-op draggable consumes leftover
    // drag deltas in the content; the nestedScroll connection eats downward post-scroll
    // leftovers before the sheet's own connection sees them. Only the drag handle (lip)
    // above the content can drag the sheet. List scrolling is untouched.
    val sheetDragShield = remember {
        object : NestedScrollConnection {
            // Post-scroll runs after the LazyColumn has taken what it can: swallow only
            // the downward leftovers (i.e. list already at its top) plus downward fling
            // velocity, so the sheet's own connection never sees them. Mid-list scrolls
            // leave nothing behind, and upward deltas pass through untouched.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = if (available.y > 0f) available else Offset.Zero

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = if (available.y > 0f) available else Velocity.Zero
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .draggable(state = rememberDraggableState {}, orientation = Orientation.Vertical)
            .nestedScroll(sheetDragShield),
    ) {
        // PrimaryTabRow gives the modern M3 look (short pill indicator on the active
        // tab). Transparent container keeps it on the sheet surface (no floating
        // slab); the divider is drawn full-width under the whole header so it
        // doesn't stop short of the close button.
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PrimaryTabRow(
                    selectedTabIndex = tab,
                    modifier = Modifier.weight(1f),
                    containerColor = Color.Transparent,
                    divider = {},
                ) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Queue") })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Library") })
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }
            HorizontalDivider()
        }
        if (tab == 0) {
            QueueTab(
                queue = queue,
                currentIndex = currentIndex,
                isOffline = isOffline,
                filtersActive = appliedFilters.isActive,
                playOrder = playOrder,
                onCycleOrder = onCycleOrder,
                onPlayAt = onPlayAt,
                onQueueRemove = onQueueRemove,
                onQueuePlayNext = onQueuePlayNext,
                onQueueMove = onQueueMove,
            )
        } else {
            LibraryTab(
                library = library,
                appliedFilters = appliedFilters,
                uploaderOptions = uploaderOptions,
                dateOptions = dateOptions,
                extOptions = extOptions,
                onApply = onApply,
                onPlayNow = onLibPlayNow,
                onPlayNext = onLibPlayNext,
                onAddToQueue = onLibAddToQueue,
            )
        }
    }
}

private fun gbString(tracks: List<MediaMessageEntity>): String = PerfTrace.section("Sheet.gbString") {
    "%.1f GB".format(tracks.sumOf { it.fileSize ?: 0L } / (1024.0 * 1024.0 * 1024.0))
}

// A row in the queue view: the original queue index (clicks/menus address rows by it) plus a
// LazyColumn key that stays stable across reorders/removals. The queue allows duplicate tracks,
// so the key is messageId + occurrence index among that track's duplicates.
private data class QueueRow(val qIdx: Int, val track: MediaMessageEntity, val key: String)

@Composable
private fun QueueTab(
    queue: List<MediaMessageEntity>,
    currentIndex: Int,
    isOffline: Boolean,
    filtersActive: Boolean,
    playOrder: PlayOrder,
    onCycleOrder: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onQueueRemove: (Int) -> Unit,
    onQueuePlayNext: (Int) -> Unit,
    onQueueMove: (Int, Int) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    // Drag-to-reorder state (handle-based; disabled while searching since row
    // positions in the view no longer match queue indices contiguously)
    var draggingQueueIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableStateOf(0f) }
    // Search narrows the *view* only; playback still follows the full queue.
    // Items carry their original queue index so clicks/menus address the right row.
    val visible = remember(queue, search) {
        PerfTrace.section("Sheet.queueSearch") {
            val q = search.trim().lowercase()
            val occurrences = HashMap<Long, Int>()
            queue.withIndex().filter { (_, t) ->
                q.isEmpty() ||
                    t.title?.lowercase()?.contains(q) == true ||
                    t.performer?.lowercase()?.contains(q) == true ||
                    t.fileName?.lowercase()?.contains(q) == true
            }.map { (qIdx, track) ->
                val occurrence = occurrences[track.messageId] ?: 0
                occurrences[track.messageId] = occurrence + 1
                QueueRow(qIdx, track, "${track.messageId}#$occurrence")
            }
        }
    }
    val listState = rememberLazyListState()
    val showScrollToTop by remember { derivedStateOf { listState.firstVisibleItemIndex > 3 } }
    val scope = rememberCoroutineScope()

    // Scroll to the playing row only when the *track* changes - keying this on `queue` yanked
    // the list back on every queue edit (reorder/remove/sync), discarding the scroll position.
    LaunchedEffect(currentIndex) {
        val row = visible.firstOrNull { it.qIdx == currentIndex } ?: return@LaunchedEffect
        val alreadyVisible = listState.layoutInfo.visibleItemsInfo.any { it.key == row.key }
        if (!alreadyVisible) listState.scrollToItem(visible.indexOf(row))
    }

    // Re-summing sizes on every recomposition (e.g. each search keystroke) showed up in traces
    val queueGb = remember(queue) { gbString(queue) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val pos = if (currentIndex >= 0) "${currentIndex + 1}" else "–"
        val suffix = buildString {
            if (filtersActive) append(" · filtered")
            if (isOffline) append(" · offline")
        }
        Text(
            text = "$pos / ${queue.size} · $queueGb$suffix",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onCycleOrder) {
            val (icon, desc) = when (playOrder) {
                PlayOrder.NEWEST_FIRST -> Pair(Icons.Default.ArrowDownward, "Newest first")
                PlayOrder.OLDEST_FIRST -> Pair(Icons.Default.ArrowUpward, "Oldest first")
                PlayOrder.SHUFFLED -> Pair(Icons.Default.Shuffle, "Shuffled")
            }
            Icon(
                icon,
                contentDescription = desc,
                tint = if (playOrder != PlayOrder.NEWEST_FIRST) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
    SheetSearchField(value = search, onValueChange = { search = it })
    val canReorder = search.isBlank()
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = 32.dp),
            modifier = Modifier.fillMaxSize().verticalScrollbar(listState, scrollbarColor()),
        ) {
            itemsIndexed(
                visible,
                key = { _, row -> row.key },
                contentType = { _, _ -> "track" },
            ) { _, row ->
                val qIdx = row.qIdx
                val track = row.track
                val isDragging = draggingQueueIndex == qIdx
                TrackRow(
                    track = track,
                    isCurrent = qIdx == currentIndex,
                    onClick = { onPlayAt(qIdx) },
                    modifier = Modifier
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragging) dragOffsetY else 0f },
                    trailing = if (canReorder) {
                        {
                            Icon(
                                Icons.Default.DragHandle,
                                contentDescription = "Reorder",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.pointerInput(qIdx) {
                                    detectDragGestures(
                                        onDragStart = {
                                            draggingQueueIndex = qIdx
                                            dragOffsetY = 0f
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragOffsetY += amount.y
                                        },
                                        onDragEnd = {
                                            val rowHeight = listState.layoutInfo.visibleItemsInfo
                                                .firstOrNull()?.size ?: 72
                                            val shift = (dragOffsetY / rowHeight).roundToInt()
                                            if (shift != 0) onQueueMove(qIdx, qIdx + shift)
                                            draggingQueueIndex = null
                                            dragOffsetY = 0f
                                        },
                                        onDragCancel = {
                                            draggingQueueIndex = null
                                            dragOffsetY = 0f
                                        },
                                    )
                                },
                            )
                        }
                    } else {
                        null
                    },
                ) { dismiss ->
                    DropdownMenuItem(
                        text = { Text("Play next") },
                        onClick = {
                            onQueuePlayNext(qIdx)
                            dismiss()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Remove from queue") },
                        onClick = {
                            onQueueRemove(qIdx)
                            dismiss()
                        },
                    )
                }
            }
        }
        ScrollToTopFab(visible = showScrollToTop, modifier = Modifier.align(Alignment.BottomCenter)) {
            scope.launch { listState.animateScrollToItem(0) }
        }
    }
}

@Composable
private fun LibraryTab(
    library: List<MediaMessageEntity>,
    appliedFilters: QueueFilters,
    uploaderOptions: List<String>,
    dateOptions: List<String>,
    extOptions: List<String>,
    onApply: (QueueFilters) -> Unit,
    onPlayNow: (MediaMessageEntity) -> Unit,
    onPlayNext: (MediaMessageEntity) -> Unit,
    onAddToQueue: (MediaMessageEntity) -> Unit,
) {
    // Draft filters: chips + search preview the library live; Apply rebuilds the queue
    var draft by remember(appliedFilters) { mutableStateOf(appliedFilters) }

    val filtered = remember(library, draft) {
        PerfTrace.section("Sheet.libraryFilter") { library.filter(draft::matches) }
    }
    // View-only sort: not part of `draft`, so it applies immediately and never gates "Apply to
    // queue". Sort by the actual message `date` (epoch-seconds string), NOT by reversing the
    // incoming order - the library arrives ordered by messageId, and forwarded/re-posted tracks
    // carry a high messageId but an older date, so a plain reversal put dates out of sequence.
    // Null/non-numeric dates sink to the bottom in either direction.
    var sortNewestFirst by remember { mutableStateOf(true) }
    val displayed = remember(filtered, sortNewestFirst) {
        PerfTrace.section("Sheet.librarySort") {
            if (sortNewestFirst) {
                filtered.sortedByDescending { it.date?.toLongOrNull() ?: Long.MIN_VALUE }
            } else {
                filtered.sortedBy { it.date?.toLongOrNull() ?: Long.MAX_VALUE }
            }
        }
    }
    val listState = rememberLazyListState()
    val showScrollToTop by remember { derivedStateOf { listState.firstVisibleItemIndex > 3 } }
    val scope = rememberCoroutineScope()

    val libraryGb = remember(library) { gbString(library) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "${library.size} tracks · $libraryGb",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
    SheetSearchField(value = draft.search, onValueChange = { draft = draft.copy(search = it) })
    // Everything wraps together in one FlowRow - the three filter chips plus the Sort toggle. Sort
    // is icon-only (just the arrow, no label) to stay narrow, so it sits at the end when there's
    // room and wraps along with the rest otherwise. Nothing scrolls or hides.
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        QueueFilterChip(
            label = "Uploader",
            selected = draft.uploaders,
            options = uploaderOptions,
            onToggle = { v ->
                draft = draft.copy(
                    uploaders = if (v in draft.uploaders) draft.uploaders - v else draft.uploaders + v,
                )
            },
            onClear = { draft = draft.copy(uploaders = emptySet()) },
        )
        QueueFilterChip(
            label = "Date",
            selected = draft.months,
            options = dateOptions,
            onToggle = { v ->
                draft = draft.copy(
                    months = if (v in draft.months) draft.months - v else draft.months + v,
                )
            },
            onClear = { draft = draft.copy(months = emptySet()) },
        )
        QueueFilterChip(
            label = "Ext",
            selected = draft.extensions,
            options = extOptions,
            onToggle = { v ->
                draft = draft.copy(
                    extensions = if (v in draft.extensions) draft.extensions - v else draft.extensions + v,
                )
            },
            onClear = { draft = draft.copy(extensions = emptySet()) },
        )
        // Icon-only Sort toggle - tinted (selected) when non-default (oldest-first).
        FilterChip(
            selected = !sortNewestFirst,
            onClick = { sortNewestFirst = !sortNewestFirst },
            label = {
                Icon(
                    if (sortNewestFirst) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                    contentDescription = if (sortNewestFirst) "Newest first" else "Oldest first",
                    modifier = Modifier.size(18.dp),
                )
            },
        )
    }
    if (draft != appliedFilters || draft.isActive) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
        ) {
            Text(
                "${filtered.size} of ${library.size} tracks",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (draft.isActive) {
                TextButton(onClick = { onApply(QueueFilters()) }) { Text("Reset") }
            }
            Button(
                enabled = draft != appliedFilters,
                onClick = { onApply(draft) },
            ) { Text("Apply to queue") }
        }
    }
    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = 32.dp),
            modifier = Modifier.fillMaxSize().verticalScrollbar(listState, scrollbarColor()),
        ) {
            itemsIndexed(
                displayed,
                key = { _, t -> t.messageId },
                contentType = { _, _ -> "track" },
            ) { _, track ->
                TrackRow(
                    track = track,
                    isCurrent = false,
                    onClick = { onPlayNow(track) },
                ) { dismiss ->
                    DropdownMenuItem(
                        text = { Text("Play next") },
                        onClick = {
                            onPlayNext(track)
                            dismiss()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Add to queue") },
                        onClick = {
                            onAddToQueue(track)
                            dismiss()
                        },
                    )
                }
            }
        }
        ScrollToTopFab(visible = showScrollToTop, modifier = Modifier.align(Alignment.BottomCenter)) {
            scope.launch { listState.animateScrollToItem(0) }
        }
    }
}

@Composable
private fun SheetSearchField(value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text("Search") },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            if (value.isNotBlank()) {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(Icons.Default.Close, contentDescription = "Clear")
                }
            }
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TrackRow(
    track: MediaMessageEntity,
    isCurrent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    menuItems: @Composable (dismiss: () -> Unit) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        ListItem(
            headlineContent = {
                Text(
                    track.title ?: track.fileName ?: "Unknown",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                )
            },
            supportingContent = {
                val artist = track.performer
                val uploader = extractUploader(track.caption)
                    ?: extractUploaderFromFilename(track.fileName)
                val duration = track.duration?.takeIf { it > 0 }?.let { formatDuration(it) }
                val date = formatTelegramDate(track.date)
                val parts = listOfNotNull(
                    artist?.takeIf { it.isNotBlank() },
                    uploader?.takeIf { it.isNotBlank() },
                    duration,
                    date,
                )
                if (parts.isNotEmpty()) {
                    Text(
                        parts.joinToString(" · "),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            trailingContent = trailing,
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.combinedClickable(
                onClick = onClick,
                onLongClick = { menuOpen = true },
            ),
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            menuItems { menuOpen = false }
        }
    }
    HorizontalDivider()
}

@Composable
private fun ScrollToTopFab(visible: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier.padding(bottom = 48.dp),
        enter = fadeIn() + scaleIn(),
        exit = fadeOut() + scaleOut(),
    ) {
        SmallFloatingActionButton(onClick = onClick) {
            Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Scroll to top")
        }
    }
}

// Cap filter dropdowns at ~7.5 menu items; the clipped partial item is the scroll affordance.
private val FILTER_MENU_MAX_HEIGHT = 360.dp

/**
 * Compose ships no scrollbar, so draw a thumb from the list's own layout info. Sized/positioned off
 * the *average* visible item height - exact for these uniform track rows, and cheap. Draws nothing
 * when the content fits (nothing to scroll).
 */
private fun Modifier.verticalScrollbar(
    state: LazyListState,
    color: Color,
    width: Dp = 3.dp,
    minThumb: Dp = 24.dp,
): Modifier = drawWithContent {
    drawContent()
    val info = state.layoutInfo
    val visible = info.visibleItemsInfo
    if (info.totalItemsCount == 0 || visible.isEmpty()) return@drawWithContent
    val avgItem = visible.sumOf { it.size }.toFloat() / visible.size
    val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    val content = avgItem * info.totalItemsCount
    if (content <= viewport) return@drawWithContent
    val scrolled = visible.first().index * avgItem - visible.first().offset
    val thumb = (viewport / content * viewport).coerceAtLeast(minThumb.toPx())
    val maxOffset = viewport - thumb
    val offset = (scrolled / (content - viewport) * maxOffset).coerceIn(0f, maxOffset)
    val barWidth = width.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(size.width - barWidth, info.viewportStartOffset + offset),
        size = Size(barWidth, thumb),
        cornerRadius = CornerRadius(barWidth / 2, barWidth / 2),
    )
}

@Composable
private fun scrollbarColor(): Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)

@Composable
private fun QueueFilterChip(
    label: String,
    selected: Set<String>,
    options: List<String>,
    onToggle: (String) -> Unit,
    onClear: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val scrollState = rememberScrollState()
    val outlineColor = MaterialTheme.colorScheme.outline
    // Menus reopen at the top - don't carry the previous scroll position across openings.
    LaunchedEffect(expanded) {
        if (expanded) scrollState.scrollTo(0)
    }
    Box {
        FilterChip(
            selected = selected.isNotEmpty(),
            onClick = { expanded = true },
            label = {
                Text(
                    when {
                        selected.isEmpty() -> label
                        selected.size == 1 -> selected.first()
                        else -> "$label · ${selected.size}"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            trailingIcon = {
                if (selected.isNotEmpty()) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "Clear $label filter",
                        modifier = Modifier.size(16.dp).clickable(onClick = onClear),
                    )
                }
            },
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            scrollState = scrollState,
            modifier = Modifier
                .heightIn(max = FILTER_MENU_MAX_HEIGHT)
                .drawWithContent {
                    drawContent()
                    val maxValue = scrollState.maxValue
                    if (maxValue <= 0) return@drawWithContent

                    val trackWidthPx = 4.dp.toPx()
                    val trackPaddingPx = 4.dp.toPx()
                    val menuHeight = size.height
                    val contentHeight = menuHeight + maxValue
                    val thumbHeight = (menuHeight * (menuHeight / contentHeight)).coerceAtLeast(16.dp.toPx())
                    val scrollProgress = scrollState.value.toFloat() / maxValue
                    val thumbOffset = trackPaddingPx + (menuHeight - thumbHeight - 2 * trackPaddingPx) * scrollProgress
                    val trackLeft = size.width - trackWidthPx - trackPaddingPx

                    val trackColor = outlineColor.copy(alpha = 0.2f)
                    val thumbColor = outlineColor.copy(alpha = 0.6f)
                    val cornerRadius = CornerRadius(trackWidthPx / 2f)

                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(trackLeft, trackPaddingPx),
                        size = Size(trackWidthPx, menuHeight - 2 * trackPaddingPx),
                        cornerRadius = cornerRadius,
                    )
                    drawRoundRect(
                        color = thumbColor,
                        topLeft = Offset(trackLeft, thumbOffset),
                        size = Size(trackWidthPx, thumbHeight),
                        cornerRadius = cornerRadius,
                    )
                },
        ) {
            options.forEach { option ->
                val isSelected = option in selected
                DropdownMenuItem(
                    text = { Text(option, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = {
                        if (isSelected) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    },
                    // Keep the menu open - multiple values can be toggled
                    onClick = { onToggle(option) },
                )
            }
        }
    }
}

@Composable
private fun StatsSheet(
    track: MediaMessageEntity?,
    audioMeta: AudioMetadata?,
    analysis: AudioAnalysisEntity?,
    isAnalyzing: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(bottom = 1.dp),
        ) {
            Icon(Icons.Outlined.Analytics, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurface)
            Text("Stats for nerds", style = MaterialTheme.typography.titleSmall)
        }

        if (audioMeta != null || track != null) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                audioMeta?.codec?.let { StatChip(Icons.Default.Memory, "Codec", it) }
                audioMeta?.sampleRateHz?.let { StatChip(Icons.Default.GraphicEq, "Sample Rate", "${"%.1f".format(it / 1000f)} kHz") }
                audioMeta?.bitDepth?.let { bd ->
                    StatChip(Icons.Outlined.AudioFile, "Bit Depth", "$bd-bit")
                    StatChip(
                        Icons.Outlined.DataObject,
                        "Decoded",
                        when (bd) {
                            16 -> "s16"
                            24 -> "s24"
                            else -> "f32"
                        },
                    )
                }
                audioMeta?.bitrateKbps?.let { StatChip(Icons.Default.Speed, "Bitrate", "$it kbps") }
                audioMeta?.channels?.let { ch ->
                    StatChip(
                        Icons.Default.SurroundSound,
                        "Channels",
                        when (ch) {
                            1 -> "Mono"
                            2 -> "2 (stereo)"
                            else -> "$ch ch"
                        },
                    )
                }
                track?.duration?.takeIf { it > 0 }?.let { StatChip(Icons.Outlined.Timer, "Duration", formatDuration(it)) }
                audioMeta?.sampleRateHz?.let { StatChip(Icons.Default.MultilineChart, "Nyquist", "${"%.1f".format(it / 2000f)} kHz") }
                track?.fileSize?.takeIf { it > 0L }?.let { bytes ->
                    StatChip(
                        Icons.Default.Storage,
                        "Size",
                        if (bytes >= 1_000_000_000L) {
                            "${"%.1f".format(bytes / 1_000_000_000.0)} GB"
                        } else {
                            "${"%.1f".format(bytes / 1_000_000.0)} MB"
                        },
                    )
                }
            }
        }

        if (isAnalyzing) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text("Analyzing audio…", style = MaterialTheme.typography.labelSmall)
            }
        } else if (analysis != null) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                StatChip(Icons.Default.TrendingUp, "Dyn Range", "${"%.2f".format(analysis.dynamicRange)} dB")
                StatChip(Icons.Default.ShowChart, "Peak", "${"%.2f".format(analysis.peakDb)} dB")
                StatChip(Icons.Default.Equalizer, "RMS", "${"%.2f".format(analysis.rmsDb)} dB")
                if (analysis.lufs > -990f) StatChip(Icons.Outlined.VolumeUp, "LUFS", "${"%.1f".format(analysis.lufs)} LUFS")
                if (analysis.truePeakDb > -990f) StatChip(Icons.Outlined.Warning, "True Peak", "${"%.2f".format(analysis.truePeakDb)} dBTP")
                StatChip(
                    if (analysis.clipping) Icons.Outlined.Report else Icons.Default.CheckCircle,
                    "Clipping",
                    if (analysis.clipping) "⚠ Yes" else "None",
                )
                StatChip(Icons.Outlined.FilterAlt, "Cutoff", "${"%.1f".format(analysis.spectralCutoffHz / 1000f)} kHz")
                if (analysis.totalSamples > 0L) {
                    val s = when {
                        analysis.totalSamples >= 1_000_000L -> "${"%.1f".format(analysis.totalSamples / 1_000_000.0)}M"
                        analysis.totalSamples >= 1_000L -> "${"%.1f".format(analysis.totalSamples / 1_000.0)}k"
                        else -> analysis.totalSamples.toString()
                    }
                    StatChip(Icons.Default.Numbers, "Samples", s)
                }
            }

            analysis.channelStatsCsv?.takeIf { it.isNotBlank() }?.let { csv ->
                val chParts = csv.split(";")
                if (chParts.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        chParts.forEachIndexed { idx, part ->
                            val vals = part.split(",")
                            val peak = vals.getOrNull(0)?.toFloatOrNull()
                            val rms = vals.getOrNull(1)?.toFloatOrNull()
                            val dr = vals.getOrNull(2)?.toFloatOrNull()
                            val line = buildString {
                                if (peak != null) append("P ${"%.1f".format(peak)}")
                                if (rms != null) append("  R ${"%.1f".format(rms)}")
                                if (dr != null) append("  DR ${"%.1f".format(dr)}")
                            }
                            if (line.isNotBlank()) StatChip(Icons.Default.GraphicEq, "Ch ${idx + 1}", line)
                        }
                    }
                }
            }

            analysis.spectrogramPath?.let { path ->
                SpectrogramView(spectrogramPath = path)
            }
        }
    }
}

@Composable
private fun StatChip(icon: ImageVector, label: String, value: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(icon, null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun SpectrogramView(spectrogramPath: String) {
    val bitmap by produceState<Bitmap?>(null, spectrogramPath) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val file = File(spectrogramPath)
                if (!file.exists()) return@runCatching null
                val bytes = file.readBytes()
                val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                val numT = buf.int
                val numF = buf.int
                if (numT <= 0 || numF <= 0) return@runCatching null
                val pixels = IntArray(numT * numF)
                for (t in 0 until numT) {
                    for (f in 0 until numF) {
                        val encoded = buf.short.toInt() and 0xFFFF
                        val v = encoded / 65535f
                        // flip Y: low freq (f=0) at bottom → row index = numF-1-f
                        pixels[t + (numF - 1 - f) * numT] = spectrogramColorArgb(v)
                    }
                }
                val bmp = Bitmap.createBitmap(numT, numF, Bitmap.Config.ARGB_8888)
                bmp.setPixels(pixels, 0, numT, 0, 0, numT, numF)
                bmp
            }.getOrNull()
        }
    }

    val bmp = bitmap
    if (bmp != null) {
        androidx.compose.foundation.Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "Spectrogram",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
    } else {
        // Fallback while loading or if file missing
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(RoundedCornerShape(8.dp)),
        ) {
            drawRect(color = androidx.compose.ui.graphics.Color(0xFF1A1A1A))
        }
    }
}

// SpotiFLAC _spekColorRGB: dark→blue/purple→magenta→red→orange→yellow→white
private val spectStopPos = floatArrayOf(0f, 0.08f, 0.18f, 0.28f, 0.40f, 0.52f, 0.65f, 0.78f, 0.90f, 1.0f)
private val spectStopR = intArrayOf(0, 0, 50, 200, 255, 255, 255, 255, 255, 255)
private val spectStopG = intArrayOf(0, 0, 30, 0, 0, 100, 180, 235, 255, 255)
private val spectStopB = intArrayOf(0, 80, 255, 200, 0, 0, 0, 30, 130, 255)

private fun spectrogramColorArgb(v: Float): Int {
    val vc = v.coerceIn(0f, 1f)
    var lo = spectStopPos.size - 2
    for (i in 1 until spectStopPos.size) {
        if (spectStopPos[i] >= vc) {
            lo = i - 1
            break
        }
    }
    val hi = lo + 1
    val t = if (spectStopPos[hi] > spectStopPos[lo]) {
        (vc - spectStopPos[lo]) / (spectStopPos[hi] - spectStopPos[lo])
    } else {
        0f
    }
    val r = (spectStopR[lo] + (spectStopR[hi] - spectStopR[lo]) * t).toInt().coerceIn(0, 255)
    val g = (spectStopG[lo] + (spectStopG[hi] - spectStopG[lo]) * t).toInt().coerceIn(0, 255)
    val b = (spectStopB[lo] + (spectStopB[hi] - spectStopB[lo]) * t).toInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

// One shared formatter: formatTelegramDate runs per visible row, and allocating a
// SimpleDateFormat per call showed up in traces. Composition is main-thread only and both call
// sites (TrackInfo, sheet track rows) are composables, so a plain val is safe here -
// SimpleDateFormat is not thread-safe, so do NOT call this off the main thread.
private val rowDateFormat = SimpleDateFormat("d MMM yyyy", Locale.getDefault())

private fun formatTelegramDate(dateStr: String?): String? {
    if (dateStr.isNullOrBlank()) return null
    return try {
        val epochSeconds = dateStr.toLong()
        rowDateFormat.format(Date(epochSeconds * 1000))
    } catch (_: Exception) {
        null
    }
}

private fun formatDuration(seconds: Int): String {
    val m = seconds / 60
    val s = seconds % 60
    return "%02d:%02d".format(m, s)
}

// Maps the app's tunnel state machine onto the library's public-link model for the sheet's QR dialog.
private fun TunnelState.toPublicLinkState() = when (this) {
    is TunnelState.Active -> PublicLinkState.Active(publicUrl)
    TunnelState.Starting -> PublicLinkState.Starting
    is TunnelState.Error -> PublicLinkState.Error(message)
    TunnelState.Off -> PublicLinkState.Off
}
