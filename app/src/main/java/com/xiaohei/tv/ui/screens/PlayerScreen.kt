package com.xiaohei.tv.ui.screens

import com.xiaohei.tv.clash.AppProxy
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import android.provider.Settings
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.xiaohei.tv.MainViewModel
import com.xiaohei.tv.data.SkipTimes
import com.xiaohei.tv.data.model.StreamInfo
import com.xiaohei.tv.data.model.VideoCard
import com.xiaohei.tv.data.model.VideoDetail
import com.xiaohei.tv.data.net.TlsCompat
import com.xiaohei.tv.ui.LoadState
import com.xiaohei.tv.ui.components.Chip
import com.xiaohei.tv.ui.components.ScreenPad
import com.xiaohei.tv.ui.components.TvButton
import com.xiaohei.tv.ui.components.TvIconButton
import com.xiaohei.tv.ui.components.formatDuration
import com.xiaohei.tv.ui.friendlyMessage
import com.xiaohei.tv.ui.theme.Accent
import com.xiaohei.tv.ui.theme.Divider
import com.xiaohei.tv.ui.theme.Gold
import com.xiaohei.tv.ui.theme.SurfaceHigh
import com.xiaohei.tv.ui.theme.TextDim
import com.xiaohei.tv.ui.theme.TextMain
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class PlayerPanel { None, Episodes, Sources, Versions, Tracks }

private data class PlaybackResume(val position: Long, val playWhenReady: Boolean)

private const val VPN_SWITCH_BUFFER_TIMEOUT_MS = 8_000L

@OptIn(UnstableApi::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    viewModel: MainViewModel,
    initialDetail: VideoDetail,
    initialSourceIndex: Int,
    initialEpisodeIndex: Int,
    initialPosition: Long,
    onClose: () -> Unit,
    onToggleOrientation: (() -> Unit)? = null,
    isLandscape: Boolean = true,
) {
    val context = LocalContext.current
    val isTv = (context as? com.xiaohei.tv.MainActivity)?.isTvDevice == true
    var volumeDialogOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    var detail by remember { mutableStateOf(initialDetail) }
    var sourceIndex by remember {
        mutableIntStateOf(initialSourceIndex.coerceIn(0, (initialDetail.sources.size - 1).coerceAtLeast(0)))
    }
    var episodeIndex by remember {
        mutableIntStateOf(initialEpisodeIndex.coerceAtLeast(0))
    }
    var versions by remember { mutableStateOf<List<VideoCard>>(emptyList()) }
    var streamState by remember { mutableStateOf<LoadState<StreamInfo>>(LoadState.Loading) }
    var panel by remember { mutableStateOf(PlayerPanel.None) }
    var controlsVisible by remember { mutableStateOf(true) }
    var lastBackAt by remember { mutableLongStateOf(0L) }
    var playbackFailure by remember { mutableStateOf<PlaybackException?>(null) }
    var actionError by remember { mutableStateOf<String?>(null) }
    val error = playbackFailure?.let { "播放失败：${it.errorCodeName}" } ?: actionError
    var isPlaying by remember { mutableStateOf(false) }
    var playbackState by remember { mutableIntStateOf(Player.STATE_IDLE) }
    var position by remember { mutableLongStateOf(initialPosition) }
    var duration by remember { mutableLongStateOf(0) }
    var seekPreview by remember { mutableStateOf<Long?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var pendingResume by remember(detail.id, detail.providerId, sourceIndex, episodeIndex) {
        mutableStateOf<PlaybackResume?>(null)
    }
    var streamRouteRevision by remember { mutableLongStateOf(viewModel.clash.vpnRouteRevision.value) }
    val vpnRouteRevision by viewModel.clash.vpnRouteRevision.collectAsStateWithLifecycle()
    var interactionTick by remember { mutableIntStateOf(0) }
    var hasStarted by remember { mutableStateOf(false) }
    var seekHintText by remember { mutableStateOf<String?>(null) }
    var seekHintTick by remember { mutableIntStateOf(0) }
    var seekBarFocused by remember { mutableStateOf(false) }
    var tracks by remember { mutableStateOf<Tracks?>(null) }
    var selectedVideoKey by remember { mutableStateOf<String?>(null) }
    var selectedAudioKey by remember { mutableStateOf<String?>(null) }
    var selectedTextKey by remember { mutableStateOf<String?>(null) }
    var skipTimes by remember(detail.id) { mutableStateOf(viewModel.skipTimesFor(detail.id)) }

    val rootFocus = remember { FocusRequester() }
    val seekFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }

    val trackSelector = remember {
        DefaultTrackSelector(context).apply {
            setParameters(buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true))
        }
    }

    val gainProcessor = remember { GainAudioProcessor() }
    val playerHttpClient = remember { TlsCompat.configure(AppProxy.configure(OkHttpClient.Builder(), detail.providerId)).build() }
    val exo = remember {
        val playerReferer = viewModel.refererFor(initialDetail.providerId)
        val httpFactory = OkHttpDataSource.Factory(playerHttpClient)
            .setUserAgent(
                "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
            )
            .apply {
                if (playerReferer.isNotBlank()) {
                    setDefaultRequestProperties(mapOf("Referer" to playerReferer))
                }
            }
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val mediaSourceFactory = DefaultMediaSourceFactory(context)
            .setDataSourceFactory(dataSourceFactory)
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(gainProcessor))
                    .setEnableFloatOutput(false)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
        }
        ExoPlayer.Builder(context, renderers)
            .setMediaSourceFactory(mediaSourceFactory)
            .setTrackSelector(trackSelector)
            .apply {
                if (isTv) {
                    setLoadControl(
                        DefaultLoadControl.Builder()
                            .setBufferDurationsMs(50_000, 90_000, 2_500, 5_000)
                            .build()
                    )
                }
            }
            .build()
            .apply { playWhenReady = true }
    }

    LaunchedEffect(skipTimes.volumePercent) {
        gainProcessor.percent = skipTimes.volumePercent.coerceIn(0, 300)
    }

    val videoChoices = remember(tracks) { videoChoicesOf(tracks) }
    val audioChoices = remember(tracks) { audioChoicesOf(tracks) }
    val textChoices = remember(tracks) { textChoicesOf(tracks) }

    val currentSource = detail.sources.getOrNull(sourceIndex)
    var hongguoVideo by remember { mutableStateOf<com.hongguotv.core.RemoteVideo?>(null) }
    val currentEpisode = currentSource?.episodes?.getOrNull(episodeIndex)
    val hasNext = currentSource?.episodes?.let { episodeIndex + 1 < it.size } == true
    val activity = context as? com.xiaohei.tv.MainActivity
    val audioManager = remember(context) { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    DisposableEffect(activity) {
        val originalBrightness = activity?.window?.attributes?.screenBrightness
        onDispose {
            if (activity != null && originalBrightness != null) {
                activity.window.attributes = activity.window.attributes.apply { screenBrightness = originalBrightness }
            }
        }
    }

    DisposableEffect(exo, detail, sourceIndex, episodeIndex) {
        var playingSince: Long? = null
        var accumulated = 0L
        var activated = false
        fun settle() {
            val now = android.os.SystemClock.elapsedRealtime()
            playingSince?.let { accumulated += (now - it).coerceAtLeast(0) }
            playingSince = if (exo.isPlaying) now else null
        }
        fun save() {
            settle()
            viewModel.saveProgress(detail, sourceIndex, episodeIndex, exo.currentPosition.coerceAtLeast(0), exo.duration.coerceAtLeast(0), accumulated)
            accumulated = 0L
        }
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                if (state == Player.STATE_READY) {
                    activated = true
                    duration = exo.duration.coerceAtLeast(0)
                }
            }
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!activated) return
                if (playing) playingSince = android.os.SystemClock.elapsedRealtime() else save()
            }
            override fun onTracksChanged(playerTracks: Tracks) { tracks = playerTracks }
            override fun onPlayerError(playerError: PlaybackException) {
                playbackFailure = playerError
            }
        }
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val periodic = object : Runnable {
            override fun run() { if (activated && exo.isPlaying) save(); handler.postDelayed(this, 30_000) }
        }
        exo.addListener(listener)
        handler.postDelayed(periodic, 30_000)
        onDispose {
            handler.removeCallbacks(periodic)
            if (activated) save()
            exo.removeListener(listener)
        }
    }
    DisposableEffect(exo) {
        onDispose { hongguoVideo?.close(); exo.release() }
    }

    LaunchedEffect(detail.id, detail.providerId) {
        versions = runCatching { viewModel.loadVersions(detail) }.getOrDefault(emptyList())
    }

    fun retryPlayback() {
        val currentPosition = if (exo.mediaItemCount > 0) exo.currentPosition else position
        pendingResume = pendingResume ?: PlaybackResume(currentPosition.coerceAtLeast(0), exo.playWhenReady)
        scope.launch(kotlinx.coroutines.Dispatchers.IO) { playerHttpClient.connectionPool.evictAll() }
        reloadKey++
    }

    LaunchedEffect(vpnRouteRevision) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            playerHttpClient.connectionPool.evictAll()
        }
    }

    LaunchedEffect(detail.id, detail.providerId, sourceIndex, episodeIndex, reloadKey) {
        streamRouteRevision = viewModel.clash.vpnRouteRevision.value
        playbackFailure = null
        actionError = null
        val resume = pendingResume
        val episode = detail.sources.getOrNull(sourceIndex)?.episodes?.getOrNull(episodeIndex)
        if (episode == null) {
            streamState = LoadState.Failure("没有可播放的剧集")
            return@LaunchedEffect
        }
        streamState = LoadState.Loading
        if (resume == null) {
            position = if (!hasStarted) initialPosition else 0L
            tracks = null
            selectedVideoKey = null
            selectedAudioKey = null
            selectedTextKey = null
            trackSelector.setParameters(
                trackSelector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            )
        }
        exo.stop()
        exo.clearMediaItems()
        hongguoVideo?.close()
        hongguoVideo = null
        try {
            val info = viewModel.resolveStream(episode.href, detail.providerId)
            streamState = LoadState.Success(info)
            val item = MediaItem.Builder().setUri(info.url)
                .apply { info.mimeType?.let(::setMimeType) }.build()
            if (info.hongguo) {
                val video = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.hongguotv.core.RemoteVideo(
                        AppProxy.configure(OkHttpClient.Builder(), detail.providerId).build(),
                        com.hongguotv.core.StreamInfo(info.url, info.hongguoKey, info.note),
                    ).prepare()
                }
                val factory = androidx.media3.datasource.DataSource.Factory {
                    com.hongguotv.nativeapp.VideoDataSource(video)
                }
                hongguoVideo = video
                exo.setMediaSource(androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(factory).createMediaSource(item))
            } else {
                exo.setMediaItem(item)
            }
            val startAt = resume?.position
                ?: maxOf(if (!hasStarted) initialPosition else 0L, skipTimes.introMs).coerceAtLeast(0)
            hasStarted = true
            position = startAt
            if (startAt > 0) exo.seekTo(startAt)
            exo.playWhenReady = resume?.playWhenReady ?: true
            pendingResume = null
            exo.prepare()
        } catch (loadError: Exception) {
            if (loadError is kotlinx.coroutines.CancellationException) throw loadError
            streamState = LoadState.Failure(loadError.friendlyMessage())
        }
    }

    LaunchedEffect(
        detail.id, detail.providerId, sourceIndex, episodeIndex, reloadKey,
        vpnRouteRevision, streamRouteRevision, streamState, playbackState, playbackFailure,
    ) {
        if (detail.providerId !in AppProxy.enabledSources || viewModel.clash.vpnRouteRevision.value == streamRouteRevision) return@LaunchedEffect
        val networkError = playbackFailure?.let {
            it.errorCode in PlaybackException.ERROR_CODE_IO_UNSPECIFIED..PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
        } == true
        if (networkError || streamState is LoadState.Failure) {
            retryPlayback()
        } else if (streamState is LoadState.Loading || playbackState == Player.STATE_BUFFERING) {
            // Keep playing from the existing buffer when the stream survives the route change.
            delay(VPN_SWITCH_BUFFER_TIMEOUT_MS)
            retryPlayback()
        }
    }

    LaunchedEffect(detail.id, sourceIndex, episodeIndex) {
        while (true) {
            if (exo.isPlaying || exo.playbackState == Player.STATE_READY) {
                val currentPosition = exo.currentPosition.coerceAtLeast(0)
                val currentDuration = exo.duration.coerceAtLeast(0)
                position = currentPosition
                duration = currentDuration
                val outro = skipTimes.outroMs
                if (!controlsVisible && hasNext && outro > 0 && currentDuration > outro &&
                    currentPosition >= currentDuration - outro
                ) {
                    episodeIndex += 1
                    return@LaunchedEffect
                }
            }
            delay(1000)
        }
    }

    LaunchedEffect(playbackState) {
        if (playbackState == Player.STATE_ENDED) {
            if (hasNext) {
                episodeIndex += 1
            } else {
                controlsVisible = true
                runCatching { playPauseFocus.requestFocus() }
            }
        }
    }

    LaunchedEffect(controlsVisible, panel, isPlaying, interactionTick, error, volumeDialogOpen, seekPreview != null) {
        if (controlsVisible && panel == PlayerPanel.None && isPlaying && error == null && !volumeDialogOpen && seekPreview == null) {
            delay(7000)
            controlsVisible = false
            runCatching { rootFocus.requestFocus() }
        }
    }

    LaunchedEffect(controlsVisible, panel, error, streamState) {
        if (error != null || streamState is LoadState.Failure) {
            controlsVisible = true
            delay(120)
            runCatching { retryFocus.requestFocus() }
        } else if (controlsVisible && panel == PlayerPanel.None) {
            delay(120)
            runCatching { playPauseFocus.requestFocus() }
        }
    }

    LaunchedEffect(seekHintTick) {
        if (seekHintTick == 0) return@LaunchedEffect
        delay(1400)
        seekHintText = null
    }

    LaunchedEffect(controlsVisible, panel) {
        if (!controlsVisible || panel != PlayerPanel.None) seekBarFocused = false
    }

    fun showControls() {
        controlsVisible = true
        interactionTick++
    }

    fun closePanel() {
        if (isTv) rootFocus.requestFocus()
        panel = PlayerPanel.None
        interactionTick++
    }

    fun seekRelative(deltaMs: Long, label: String) {
        val max = exo.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = (exo.currentPosition + deltaMs).coerceIn(0, max)
        exo.seekTo(target)
        position = target
        seekHintText = "$label · ${formatDuration(target)}"
        seekHintTick++
    }

    fun updateSkipTimes(next: SkipTimes) {
        if (next == skipTimes) return
        skipTimes = next
        viewModel.saveSkipTimes(detail.id, next)
        showControls()
    }

    fun applyVideoChoice(choice: TrackChoice?) {
        selectedVideoKey = choice?.key
        val params = trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (choice != null) {
            params.setOverrideForType(TrackSelectionOverride(choice.group, choice.index))
        }
        trackSelector.setParameters(params.build())
    }

    fun applyAudioChoice(choice: TrackChoice?) {
        selectedAudioKey = choice?.key
        val params = trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        if (choice != null) {
            params.setOverrideForType(TrackSelectionOverride(choice.group, choice.index))
        }
        trackSelector.setParameters(params.build())
    }

    fun applyTextChoice(choice: TrackChoice?) {
        selectedTextKey = choice?.key
        val params = trackSelector.buildUponParameters()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, choice == null)
        if (choice != null) {
            params.setOverrideForType(TrackSelectionOverride(choice.group, choice.index))
        }
        trackSelector.setParameters(params.build())
    }

    fun handleBack() {
        when {
            panel != PlayerPanel.None -> {
                lastBackAt = 0L
                closePanel()
            }
            controlsVisible -> {
                lastBackAt = 0L
                rootFocus.requestFocus()
                controlsVisible = false
                seekPreview = null
            }
            else -> {
                val now = android.os.SystemClock.elapsedRealtime()
                if (lastBackAt != 0L && now - lastBackAt <= 5_000) {
                    lastBackAt = 0L
                    onClose()
                } else {
                    lastBackAt = now
                    android.widget.Toast.makeText(
                        context,
                        "5秒内再次按返回键退出播放",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }

    BackHandler { handleBack() }
    val currentBackHandler by rememberUpdatedState(::handleBack)
    DisposableEffect(activity, isTv) {
        if (activity != null && isTv) {
            val backHandler = { currentBackHandler() }
            activity.playerBackHandler = backHandler
            onDispose {
                if (activity.playerBackHandler === backHandler) activity.playerBackHandler = null
            }
        } else {
            onDispose {}
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                interactionTick++
                if (isTv && event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_MENU && panel == PlayerPanel.None) {
                    showControls()
                    return@onPreviewKeyEvent true
                }
                if (!controlsVisible) {
                    when (event.key) {
                        Key.DirectionUp, Key.DirectionDown -> {
                            if (isTv && detail.providerId == "hongguo") {
                                if (event.nativeKeyEvent.repeatCount == 0) {
                                    val next = episodeIndex + if (event.key == Key.DirectionDown) 1 else -1
                                    val count = currentSource?.episodes?.size ?: 0
                                    if (next in 0 until count) episodeIndex = next
                                    else { seekHintText = if (next < 0) "已经是第一集" else "已经是最后一集"; seekHintTick++ }
                                }
                            } else showControls()
                            true
                        }
                        Key.DirectionLeft -> {
                            seekRelative(-10_000, "快退 10 秒")
                            true
                        }
                        Key.DirectionRight -> {
                            seekRelative(10_000, "快进 10 秒")
                            true
                        }
                        Key.DirectionCenter, Key.Enter -> {
                            if (exo.isPlaying) exo.pause() else exo.play()
                            showControls()
                            true
                        }
                        Key.Back -> false
                        else -> {
                            showControls()
                            true
                        }
                    }
                } else {
                    false
                }
            }
            .focusable(),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exo
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    isFocusable = false
                    isFocusableInTouchMode = false
                    keepScreenOn = true
                }
            },
            update = { view ->
                view.player = exo
            },
            modifier = Modifier.fillMaxSize(),
        )

        // A tap on the video reveals the same controls available to a TV remote.
        Box(Modifier.fillMaxSize().pointerInput(isTv, detail.providerId, isLandscape, episodeIndex, currentSource, panel) {
            if (isTv) return@pointerInput
            var startX = 0f
            var dx = 0f
            var dy = 0f
            var mode = 0 // 1: seek, 2: brightness, 3: volume, 4: episode
            var startPosition = 0L
            var startBrightness = 0.5f
            var startVolume = 0
            var targetPosition = 0L
            detectDragGestures(
                onDragStart = { point ->
                    startX = point.x
                    dx = 0f; dy = 0f; mode = 0
                    startPosition = exo.currentPosition.coerceAtLeast(0)
                    targetPosition = startPosition
                    val windowBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
                    startBrightness = if (windowBrightness >= 0f) windowBrightness else runCatching {
                        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
                    }.getOrDefault(0.5f)
                    startVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                },
                onDragEnd = {
                    if (mode == 1 && exo.duration > 0) { exo.seekTo(targetPosition); position = targetPosition }
                    if (mode == 4 && abs(dy) > size.height * 0.12f) {
                        val next = episodeIndex + if (dy < 0) 1 else -1
                        val count = currentSource?.episodes?.size ?: 0
                        if (next in 0 until count) { episodeIndex = next; seekHintText = "第${next + 1}集" }
                        else seekHintText = if (next < 0) "已经是第一集" else "已经是最后一集"
                    }
                    seekPreview = null
                    if (mode != 0) seekHintTick++
                },
                onDragCancel = { seekPreview = null; seekHintTick++ },
                onDrag = { change, amount ->
                    if (panel != PlayerPanel.None) return@detectDragGestures
                    dx += amount.x; dy += amount.y
                    if (mode == 0 && maxOf(abs(dx), abs(dy)) > viewConfiguration.touchSlop) {
                        mode = if (abs(dx) > abs(dy)) 1 else if (detail.providerId == "hongguo" && startX in size.width * 0.3f..size.width * 0.7f) 4 else if (startX < size.width / 2f) 2 else 3
                    }
                    when (mode) {
                        1 -> if (exo.duration > 0) {
                            val range = minOf(exo.duration, 600_000L)
                            targetPosition = (startPosition + (dx / size.width * range).toLong()).coerceIn(0L, exo.duration)
                            seekPreview = targetPosition
                            seekHintText = "进度 ${formatDuration(targetPosition)} / ${formatDuration(exo.duration)}"
                        }
                        2 -> {
                            val value = (startBrightness - dy / size.height).coerceIn(0.01f, 1f)
                            activity?.window?.attributes = activity?.window?.attributes?.apply { screenBrightness = value }
                            seekHintText = "亮度 ${(value * 100).roundToInt()}%"
                        }
                        3 -> {
                            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                            val value = (startVolume - dy / size.height * max).roundToInt().coerceIn(0, max)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
                            seekHintText = "音量 ${if (max > 0) value * 100 / max else 0}%"
                        }
                        4 -> seekHintText = if (dy < 0) "上滑切换下一集" else "下滑切换上一集"
                    }
                    if (mode != 0) { change.consume(); seekHintTick++ }
                },
            )
        }.clickable { if (!isTv && controlsVisible && panel == PlayerPanel.None) controlsVisible = false else showControls() })

        if (streamState is LoadState.Loading || (isPlaying.not() && playbackState == Player.STATE_BUFFERING)) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Accent, strokeWidth = 3.dp, modifier = Modifier.size(46.dp))
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = if (streamState is LoadState.Loading) "正在解析播放地址…" else "缓冲中…",
                        color = TextDim,
                        fontSize = 16.sp,
                    )
                    currentEpisode?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it.name, color = TextMain, fontSize = 15.sp)
                    }
                }
            }
        }

        if (error != null) {
            PlayerErrorOverlay(
                message = error,
                retryFocus = retryFocus,
                onRetry = { retryPlayback() },
                onClose = onClose,
            )
        } else if (streamState is LoadState.Failure) {
            PlayerErrorOverlay(
                message = (streamState as LoadState.Failure).message,
                retryFocus = retryFocus,
                onRetry = { retryPlayback() },
                onClose = onClose,
            )
        }

        if (controlsVisible && panel == PlayerPanel.None) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(listOf(Color(0xD9000000), Color.Transparent))
                    )
                    .padding(start = ScreenPad, end = ScreenPad, top = 24.dp, bottom = 34.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlayerIconButton(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    onClick = onClose,
                )
                Spacer(Modifier.width(18.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = detail.title,
                        color = TextMain,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = listOf(
                            currentEpisode?.name,
                            currentSource?.name,
                            detail.language.takeIf { it.isNotBlank() },
                        ).filterNotNull().joinToString(" · "),
                        color = TextDim,
                        fontSize = 14.sp,
                        maxLines = 1,
                    )
                }
                if (onToggleOrientation != null) {
                    PlayerIconButton(
                        icon = Icons.Filled.ScreenRotation,
                        contentDescription = if (isLandscape) "切换竖屏" else "切换横屏",
                        onClick = { onToggleOrientation(); showControls() },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))
                    )
                    .padding(start = ScreenPad, end = ScreenPad, top = 40.dp, bottom = 36.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(formatDuration(seekPreview ?: position), color = TextMain, fontSize = 14.sp)
                    if (!isTv) {
                        MobileSeekBar(
                            progress = if (duration > 0) ((seekPreview ?: position).toFloat() / duration).coerceIn(0f, 1f) else 0f,
                            enabled = duration > 0,
                            onPreview = { fraction -> seekPreview = (duration * fraction).toLong().coerceIn(0L, duration) },
                            onFinish = {
                                seekPreview?.let { target -> exo.seekTo(target); position = target }
                                seekPreview = null
                                showControls()
                            },
                            onCancel = { seekPreview = null; showControls() },
                            modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
                        )
                    } else Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 14.dp)
                            .height(if (seekBarFocused) 38.dp else 24.dp)
                            .focusRequester(seekFocus)
                            .onFocusChanged { seekBarFocused = it.isFocused }
                            .focusProperties { down = playPauseFocus }
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                when (event.key) {
                                    Key.DirectionLeft -> {
                                        seekRelative(-10_000, "快退 10 秒")
                                        showControls()
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        seekRelative(10_000, "快进 10 秒")
                                        showControls()
                                        true
                                    }
                                    else -> false
                                }
                            }
                            .focusable()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (seekBarFocused) Color(0xB312161D) else Color.Transparent)
                            .border(
                                width = 2.dp,
                                color = if (seekBarFocused) Gold else Color.Transparent,
                                shape = RoundedCornerShape(10.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp)
                                .height(if (seekBarFocused) 6.dp else 4.dp),
                        ) {
                            val progress = if (duration > 0) {
                                (position.toFloat() / duration).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(Color(0x55FFFFFF)),
                            )
                            Box(
                                Modifier
                                    .fillMaxWidth(progress)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(Accent),
                            )
                            if (seekBarFocused) {
                                Box(
                                    Modifier
                                        .align(Alignment.CenterStart)
                                        .offset(x = (maxWidth - 14.dp) * progress)
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(Gold)
                                        .border(2.dp, Color.White, CircleShape),
                                )
                            }
                        }
                    }
                    Text(formatDuration(duration), color = TextDim, fontSize = 14.sp)
                }
                Spacer(Modifier.height(12.dp))
                AdaptivePlayerControls(isTv = isTv) {
                    PlayerIconButton(
                        icon = Icons.Filled.Replay10,
                        contentDescription = "快退 10 秒",
                        onClick = {
                            seekRelative(-10_000, "快退 10 秒")
                            showControls()
                        },
                    )
                    PlayerIconButton(
                        icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "暂停" else "播放",
                        onClick = {
                            if (exo.isPlaying) exo.pause() else exo.play()
                            showControls()
                        },
                        primary = true,
                        focusRequester = playPauseFocus,
                        modifier = Modifier.focusProperties { up = seekFocus },
                    )
                    PlayerIconButton(
                        icon = Icons.Filled.Forward10,
                        contentDescription = "快进 10 秒",
                        onClick = {
                            seekRelative(10_000, "快进 10 秒")
                            showControls()
                        },
                    )
                    Spacer(Modifier.width(10.dp))
                    TvButton(
                        text = "选集",
                        onClick = {
                            panel = PlayerPanel.Episodes
                            showControls()
                        },
                    )
                    if (detail.sources.size > 1) {
                        TvButton(
                            text = "线路",
                            onClick = {
                                panel = PlayerPanel.Sources
                                showControls()
                            },
                        )
                    }
                    if (versions.isNotEmpty()) {
                        TvButton(
                            text = "版本",
                            onClick = {
                                panel = PlayerPanel.Versions
                                showControls()
                            },
                        )
                    }
                    TvButton(
                        text = "画质字幕",
                        onClick = {
                            panel = PlayerPanel.Tracks
                            showControls()
                        },
                    )
                    if (hasNext) {
                        TvButton(
                            text = "下一集",
                            onClick = {
                                episodeIndex += 1
                                panel = PlayerPanel.None
                            },
                        )
                    }
                    SkipTimeButton(
                        label = "设置片头",
                        valueMs = skipTimes.introMs,
                        onCapture = {
                            val max = exo.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                            val current = (exo.currentPosition.coerceAtLeast(0) / 1000 * 1000)
                            updateSkipTimes(
                                skipTimes.copy(
                                    introMs = current.coerceAtMost(max),
                                )
                            )
                        },
                        onClear = {
                            updateSkipTimes(skipTimes.copy(introMs = 0))
                        },
                        onAdjust = { delta ->
                            val max = exo.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                            updateSkipTimes(
                                skipTimes.copy(
                                    introMs = (skipTimes.introMs + delta).coerceIn(0, max),
                                )
                            )
                        },
                    )
                    SkipTimeButton(
                        label = "设置片尾",
                        valueMs = skipTimes.outroMs,
                        onCapture = {
                            val max = exo.duration.takeIf { it > 0 } ?: duration
                            val remaining = if (max > 0) {
                                (max - exo.currentPosition).coerceAtLeast(0) / 1000 * 1000
                            } else {
                                0L
                            }
                            updateSkipTimes(skipTimes.copy(outroMs = remaining.coerceAtMost(max)))
                        },
                        onClear = {
                            updateSkipTimes(skipTimes.copy(outroMs = 0))
                        },
                        onAdjust = { delta ->
                            val max = exo.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
                            updateSkipTimes(
                                skipTimes.copy(
                                    outroMs = (skipTimes.outroMs + delta).coerceIn(0, max),
                                )
                            )
                        },
                    )
                    TvButton(
                        text = "声音 ${skipTimes.volumePercent}%",
                        onClick = { if (!isTv) { volumeDialogOpen = true; showControls() } },
                        modifier = Modifier.onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                                Key.DirectionUp -> { updateSkipTimes(skipTimes.copy(volumePercent = (skipTimes.volumePercent + 10).coerceAtMost(300))); true }
                                Key.DirectionDown -> { updateSkipTimes(skipTimes.copy(volumePercent = (skipTimes.volumePercent - 10).coerceAtLeast(0))); true }
                                else -> false
                            }
                        },
                    )
                }
            }
        }

        if (volumeDialogOpen) {
            AlertDialog(
                onDismissRequest = { volumeDialogOpen = false; showControls() },
                title = { Text("声音 ${skipTimes.volumePercent}%") },
                text = {
                    Slider(
                        value = skipTimes.volumePercent.toFloat(),
                        onValueChange = { updateSkipTimes(skipTimes.copy(volumePercent = it.toInt())) },
                        valueRange = 0f..300f,
                    )
                },
                confirmButton = { TextButton(onClick = { volumeDialogOpen = false; showControls() }) { Text("完成") } },
            )
        }

        if (panel != PlayerPanel.None) {
            PlayerSidePanel(
                panel = panel,
                detail = detail,
                sourceIndex = sourceIndex,
                episodeIndex = episodeIndex,
                versions = versions,
                tracksLoaded = tracks != null,
                videoChoices = videoChoices,
                audioChoices = audioChoices,
                textChoices = textChoices,
                selectedVideoKey = selectedVideoKey,
                selectedAudioKey = selectedAudioKey,
                selectedTextKey = selectedTextKey,
                onSelectVideo = { applyVideoChoice(it) },
                onSelectAudio = { applyAudioChoice(it) },
                onSelectText = { applyTextChoice(it) },
                onClose = { closePanel() },
                onSelectEpisode = { index ->
                    episodeIndex = index
                    panel = PlayerPanel.None
                    showControls()
                },
                onSelectSource = { index ->
                    sourceIndex = index
                    episodeIndex = episodeIndex.coerceAtMost(
                        (detail.sources.getOrNull(index)?.episodes?.lastIndex ?: 0).coerceAtLeast(0)
                    )
                    panel = PlayerPanel.None
                    showControls()
                },
                onSelectVersion = { card ->
                    panel = PlayerPanel.None
                    scope.launch {
                        streamState = LoadState.Loading
                        runCatching { viewModel.loadDetail(card.id, card.providerId) }
                            .onSuccess { newDetail ->
                                hasStarted = true
                                val keepEpisode = episodeIndex
                                detail = newDetail
                                sourceIndex = 0
                                episodeIndex = keepEpisode.coerceAtMost(
                                    (newDetail.sources.firstOrNull()?.episodes?.lastIndex ?: 0).coerceAtLeast(0)
                                )
                            }
                            .onFailure { actionError = it.friendlyMessage() }
                    }
                },
            )
        }

        seekHintText?.let { hint ->
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xD91A2029))
                        .padding(horizontal = 28.dp, vertical = 14.dp),
                ) {
                    Text(hint, color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                }
            }
        }


    }
}

@Composable
private fun MobileSeekBar(
    progress: Float,
    enabled: Boolean,
    onPreview: (Float) -> Unit,
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentPreview by rememberUpdatedState(onPreview)
    val currentFinish by rememberUpdatedState(onFinish)
    val currentCancel by rememberUpdatedState(onCancel)
    BoxWithConstraints(
        modifier = modifier.height(48.dp).pointerInput(enabled) {
            if (!enabled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val inset = 7.dp.toPx()
                val trackWidth = (size.width - 2 * inset).coerceAtLeast(1f)
                fun preview(x: Float) = currentPreview(((x - inset) / trackWidth).coerceIn(0f, 1f))
                var finished = false
                try {
                    preview(down.position.x)
                    down.consume()
                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        preview(change.position.x)
                        change.consume()
                        if (!change.pressed) {
                            finished = true
                            currentFinish()
                        }
                    } while (!finished)
                } finally {
                    if (!finished) currentCancel()
                }
            }
        },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 7.dp).height(4.dp).clip(CircleShape).background(Color(0x55FFFFFF)))
        Box(Modifier.fillMaxWidth().padding(horizontal = 7.dp).height(4.dp)) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().clip(CircleShape).background(Accent))
        }
        Box(Modifier.offset(x = (maxWidth - 14.dp) * progress).size(14.dp).clip(CircleShape).background(if (enabled) Accent else TextDim))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdaptivePlayerControls(isTv: Boolean, content: @Composable () -> Unit) {
    if (!isTv && LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) { content() }
    } else {
        Layout(
            content = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(if (isTv) 10.dp else 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { content() }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { measurables, constraints ->
            val row = measurables.single().measure(Constraints(maxWidth = Constraints.Infinity, maxHeight = constraints.maxHeight))
            val scale = if (row.width > constraints.maxWidth) constraints.maxWidth.toFloat() / row.width else 1f
            layout(constraints.maxWidth, (row.height * scale).toInt()) {
                row.placeWithLayer(0, 0) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                }
            }
        }
    }
}

@Composable
private fun SkipTimeButton(
    label: String,
    valueMs: Long,
    onCapture: () -> Unit,
    onClear: () -> Unit,
    onAdjust: (Long) -> Unit,
) {
    var lastPressAt by remember { mutableLongStateOf(0L) }
    TvButton(
        text = "$label ${formatDuration(valueMs)}",
        onClick = {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastPressAt <= 400) {
                lastPressAt = 0L
                onClear()
            } else {
                lastPressAt = now
                onCapture()
            }
        },
        modifier = Modifier.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (event.key) {
                Key.DirectionUp -> {
                    onAdjust(1000L)
                    true
                }
                Key.DirectionDown -> {
                    onAdjust(-1000L)
                    true
                }
                else -> false
            }
        },
    )
}

@Composable
private fun PlayerIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, label = "playerBtnScale")
    val background by animateColorAsState(
        when {
            primary -> Accent
            focused -> SurfaceHigh
            else -> Color(0x33000000)
        },
        label = "playerBtnBg",
    )
    val shape = CircleShape
    Box(
        modifier = modifier
            .size(56.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(background)
            .border(if (focused) 3.dp else 1.dp, if (focused) Gold else Color(0x55FFFFFF), shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (primary) Color.White else TextMain,
            modifier = Modifier.size(28.dp),
        )
    }
}

@Composable
private fun PlayerErrorOverlay(
    message: String,
    retryFocus: FocusRequester,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99000000)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, color = Color(0xFFFF8A80), fontSize = 17.sp)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TvButton(
                    text = "重试",
                    onClick = onRetry,
                    primary = true,
                    focusRequester = retryFocus,
                )
                TvButton("返回", onClick = onClose)
            }
        }
    }
}

private data class SaveSnapshot(
    val detail: VideoDetail,
    val sourceIndex: Int,
    val episodeIndex: Int,
    val position: Long,
    val duration: Long,
)

private data class TrackChoice(
    val key: String,
    val label: String,
    val group: TrackGroup,
    val index: Int,
    val height: Int = 0,
)

private fun videoChoicesOf(tracks: Tracks?): List<TrackChoice> {
    if (tracks == null) return emptyList()
    val byHeight = LinkedHashMap<Int, TrackChoice>()
    for (group in tracks.groups) {
        if (group.type != C.TRACK_TYPE_VIDEO) continue
        for (index in 0 until group.length) {
            if (!group.isTrackSupported(index)) continue
            val height = group.getTrackFormat(index).height
            if (height <= 0 || byHeight.containsKey(height)) continue
            byHeight[height] = TrackChoice(
                key = "video-$height",
                label = "${height}P",
                group = group.mediaTrackGroup,
                index = index,
                height = height,
            )
        }
    }
    return byHeight.values.sortedByDescending { it.height }
}

private fun audioChoicesOf(tracks: Tracks?): List<TrackChoice> {
    if (tracks == null) return emptyList()
    val result = mutableListOf<TrackChoice>()
    val usedLabels = mutableSetOf<String>()
    for (group in tracks.groups) {
        if (group.type != C.TRACK_TYPE_AUDIO) continue
        for (index in 0 until group.length) {
            if (!group.isTrackSupported(index)) continue
            val format = group.getTrackFormat(index)
            val number = result.size + 1
            val base = format.label?.takeIf { it.isNotBlank() }
                ?: languageLabel(format.language)
                ?: "音轨 $number"
            val label = if (usedLabels.add(base)) base else "$base $number"
            result += TrackChoice("audio-$number", label, group.mediaTrackGroup, index)
        }
    }
    return result
}

private fun textChoicesOf(tracks: Tracks?): List<TrackChoice> {
    if (tracks == null) return emptyList()
    val result = mutableListOf<TrackChoice>()
    val usedLabels = mutableSetOf<String>()
    for (group in tracks.groups) {
        if (group.type != C.TRACK_TYPE_TEXT) continue
        for (index in 0 until group.length) {
            if (!group.isTrackSupported(index)) continue
            val format = group.getTrackFormat(index)
            val number = result.size + 1
            val base = format.label?.takeIf { it.isNotBlank() }
                ?: languageLabel(format.language)
                ?: "字幕 $number"
            val label = if (usedLabels.add(base)) base else "$base $number"
            result += TrackChoice("text-$number", label, group.mediaTrackGroup, index)
        }
    }
    return result
}

private fun languageLabel(language: String?): String? {
    val code = language?.substringBefore('-')?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
    return when (code) {
        "zh", "chi", "zho" -> "中文"
        "yue" -> "粤语"
        "en", "eng" -> "英语"
        "ja", "jpn" -> "日语"
        "ko", "kor" -> "韩语"
        "th", "tha" -> "泰语"
        "fr", "fra", "fre" -> "法语"
        "de", "deu", "ger" -> "德语"
        "es", "spa" -> "西班牙语"
        "ru", "rus" -> "俄语"
        "pt", "por" -> "葡萄牙语"
        "it", "ita" -> "意大利语"
        else -> null
    }
}

@Composable
private fun TrackSectionLabel(text: String) {
    Text(
        text = text,
        color = TextMain,
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
private fun TrackHint(text: String) {
    Text(text = text, color = TextDim, fontSize = 13.sp)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerSidePanel(
    panel: PlayerPanel,
    detail: VideoDetail,
    sourceIndex: Int,
    episodeIndex: Int,
    versions: List<VideoCard>,
    tracksLoaded: Boolean,
    videoChoices: List<TrackChoice>,
    audioChoices: List<TrackChoice>,
    textChoices: List<TrackChoice>,
    selectedVideoKey: String?,
    selectedAudioKey: String?,
    selectedTextKey: String?,
    onSelectVideo: (TrackChoice?) -> Unit,
    onSelectAudio: (TrackChoice?) -> Unit,
    onSelectText: (TrackChoice?) -> Unit,
    onClose: () -> Unit,
    onSelectEpisode: (Int) -> Unit,
    onSelectSource: (Int) -> Unit,
    onSelectVersion: (VideoCard) -> Unit,
) {
    val episodes = detail.sources.getOrNull(sourceIndex)?.episodes.orEmpty()
    val gridState = rememberLazyGridState()
    val itemFocus = remember { FocusRequester() }

    val title = when (panel) {
        PlayerPanel.Episodes -> "选集"
        PlayerPanel.Sources -> "播放线路"
        PlayerPanel.Versions -> "版本 / 语言"
        PlayerPanel.Tracks -> "画质 / 音轨 / 字幕"
        PlayerPanel.None -> ""
    }
    val subtitle = when (panel) {
        PlayerPanel.Episodes -> if (episodes.isEmpty()) "暂无剧集" else "第 ${episodeIndex + 1} 集 · 共 ${episodes.size} 集"
        PlayerPanel.Sources -> "共 ${detail.sources.size} 条线路"
        PlayerPanel.Versions -> "共 ${versions.size} 个版本"
        PlayerPanel.Tracks -> if (!tracksLoaded) {
            "正在读取音轨信息…"
        } else {
            "清晰度 ${videoChoices.size} · 音轨 ${audioChoices.size} · 字幕 ${textChoices.size}"
        }
        PlayerPanel.None -> ""
    }

    LaunchedEffect(panel, sourceIndex) {
        if (panel == PlayerPanel.Episodes && episodes.isNotEmpty()) {
            runCatching { gridState.scrollToItem(episodeIndex.coerceIn(0, episodes.lastIndex)) }
        }
        delay(100)
        runCatching { itemFocus.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xA6000000)),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .width(420.dp)
                .fillMaxHeight()
                .background(Color(0xFF12161D))
                .padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, color = TextMain, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(3.dp))
                    Text(subtitle, color = TextDim, fontSize = 13.sp)
                }
                TvIconButton(
                    icon = Icons.Filled.Close,
                    contentDescription = "关闭",
                    onClick = onClose,
                )
            }
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Divider),
            )
            Spacer(Modifier.height(16.dp))
            when (panel) {
                PlayerPanel.Episodes -> {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(96.dp),
                        state = gridState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(episodes.size) { index ->
                            Chip(
                                text = episodes[index].name,
                                selected = index == episodeIndex,
                                onClick = { onSelectEpisode(index) },
                                focusRequester = if (index == episodeIndex) itemFocus else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp),
                            )
                        }
                    }
                }
                PlayerPanel.Sources -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(1),
                        state = gridState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(detail.sources.size) { index ->
                            val source = detail.sources[index]
                            Chip(
                                text = "${source.name.ifBlank { "线路${index + 1}" }}（${source.episodes.size} 集）",
                                selected = index == sourceIndex,
                                onClick = { onSelectSource(index) },
                                focusRequester = if (index == sourceIndex) itemFocus else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp),
                            )
                        }
                    }
                }
                PlayerPanel.Versions -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(1),
                        state = gridState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(versions.size) { index ->
                            val version = versions[index]
                            Chip(
                                text = version.title,
                                selected = version.id == detail.id,
                                onClick = { onSelectVersion(version) },
                                focusRequester = if (index == 0) itemFocus else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp),
                            )
                        }
                    }
                }
                PlayerPanel.Tracks -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item { TrackSectionLabel("清晰度") }
                        item {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Chip(
                                    text = "自动",
                                    selected = selectedVideoKey == null,
                                    onClick = { onSelectVideo(null) },
                                    focusRequester = itemFocus,
                                    modifier = Modifier.heightIn(min = 42.dp),
                                )
                                videoChoices.forEach { choice ->
                                    Chip(
                                        text = choice.label,
                                        selected = selectedVideoKey == choice.key,
                                        onClick = { onSelectVideo(choice) },
                                        modifier = Modifier.heightIn(min = 42.dp),
                                    )
                                }
                            }
                        }
                        if (videoChoices.isEmpty()) {
                            item {
                                TrackHint(if (tracksLoaded) "当前线路没有可切换的清晰度" else "正在读取…")
                            }
                        } else if (videoChoices.size == 1) {
                            item { TrackHint("当前线路仅有一种清晰度") }
                        }

                        item {
                            Spacer(Modifier.height(4.dp))
                            TrackSectionLabel("音轨")
                        }
                        if (audioChoices.size <= 1) {
                            item {
                                TrackHint(
                                    when {
                                        !tracksLoaded -> "正在读取…"
                                        audioChoices.isEmpty() -> "当前影片没有音轨信息"
                                        else -> "当前线路只有一条音轨（${audioChoices.first().label}）"
                                    }
                                )
                            }
                        } else {
                            item {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Chip(
                                        text = "自动",
                                        selected = selectedAudioKey == null,
                                        onClick = { onSelectAudio(null) },
                                        modifier = Modifier.heightIn(min = 42.dp),
                                    )
                                    audioChoices.forEach { choice ->
                                        Chip(
                                            text = choice.label,
                                            selected = selectedAudioKey == choice.key,
                                            onClick = { onSelectAudio(choice) },
                                            modifier = Modifier.heightIn(min = 42.dp),
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            Spacer(Modifier.height(4.dp))
                            TrackSectionLabel("字幕")
                        }
                        if (textChoices.isEmpty()) {
                            item {
                                TrackHint(if (tracksLoaded) "当前影片没有内置字幕" else "正在读取…")
                            }
                        } else {
                            item {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Chip(
                                        text = "关闭",
                                        selected = selectedTextKey == null,
                                        onClick = { onSelectText(null) },
                                        modifier = Modifier.heightIn(min = 42.dp),
                                    )
                                    textChoices.forEach { choice ->
                                        Chip(
                                            text = choice.label,
                                            selected = selectedTextKey == choice.key,
                                            onClick = { onSelectText(choice) },
                                            modifier = Modifier.heightIn(min = 42.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                PlayerPanel.None -> Unit
            }
            Text(
                text = "按返回键关闭",
                color = TextDim,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}

private class GainAudioProcessor : BaseAudioProcessor() {
    @Volatile var percent: Int = 100

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val output = replaceOutputBuffer(inputBuffer.remaining()).order(ByteOrder.nativeOrder())
        inputBuffer.order(ByteOrder.nativeOrder())
        val gain = percent
        while (inputBuffer.remaining() >= 2) {
            val sample = inputBuffer.short.toInt()
            output.putShort((sample * gain / 100).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
        }
        output.flip()
    }
}
