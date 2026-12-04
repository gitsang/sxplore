package com.sxplore.app.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.ui.PlayerView
import com.sxplore.app.SxploreApp
import com.sxplore.app.caption.CaptionConfig
import com.sxplore.app.caption.CaptionCue
import com.sxplore.app.caption.CaptionEngine
import com.sxplore.app.proxy.StreamProxy
import com.sxplore.app.util.formatSpeed
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Built-in player: Media3/ExoPlayer with folder playlist and fully custom
 * controls (no native controller, no dimming scrim).
 *
 * Bottom bar: seek + prev / -10s / play-pause / +10s / next / speed / pin.
 * Top right: Subtitles, Audio, Repeat dropdowns. Subtitles include embedded
 * tracks, external files and live AI captions (original / translated /
 * bilingual). Controls auto-hide unless pinned (settings or pin button);
 * tapping the video toggles them.
 */
class PlayerActivity : ComponentActivity() {

    private var player: ExoPlayer? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var errorMsg by mutableStateOf<String?>(null)

    private var isBuffering by mutableStateOf(true)
    private var isPlaying by mutableStateOf(false)
    private var startPct by mutableIntStateOf(0)
    private var bufferedAheadMs by mutableStateOf(0L)
    private var speedBps by mutableStateOf(0L)
    private var showLiveSpeed = true
    private var everPlayed = false

    private var playbackSpeed by mutableFloatStateOf(1f)
    private var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_ALL)
    private var currentTitle by mutableStateOf("")

    // Custom controls
    private var controlsVisible by mutableStateOf(true)
    private var pinnedControls by mutableStateOf(false)
    private var subMenuExpanded by mutableStateOf(false)
    private var audioMenuExpanded by mutableStateOf(false)
    private var repeatMenuExpanded by mutableStateOf(false)
    private var speedMenuExpanded by mutableStateOf(false)
    private var positionMs by mutableStateOf(0L)
    private var durationMs by mutableStateOf(0L)
    private var dragFraction by mutableStateOf<Float?>(null)
    private var selectedTextKey by mutableStateOf("off")
    private var selectedAudioKey by mutableStateOf("")

    private var titles = arrayListOf<String>()
    private var urls = arrayListOf<String>()
    private var subUrls = arrayListOf<String>()
    private var subTitles = arrayListOf<String>()

    // AI live captions: off / live / translated / bilingual
    private var captionMode by mutableStateOf("off")
    private var captionCues by mutableStateOf<List<CaptionCue>>(emptyList())
    private var displayedCue by mutableStateOf<CaptionCue?>(null)
    private var captionStatus by mutableStateOf<String?>(null)
    private var captionEngine: CaptionEngine? = null

    // ExoPlayer must only be touched on the main thread; the caption worker
    // reads this cached position instead (updated by the main-thread poller).
    @Volatile private var cachedPositionMs: Long = 0L
    private var lastCueCount = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val intentUrls = intent.getStringArrayListExtra(EXTRA_URLS)
        if (intentUrls.isNullOrEmpty()) {
            finish()
            return
        }
        urls = intentUrls
        titles = intent.getStringArrayListExtra(EXTRA_TITLES) ?: arrayListOf()
        subUrls = intent.getStringArrayListExtra(EXTRA_SUB_URLS) ?: arrayListOf()
        subTitles = intent.getStringArrayListExtra(EXTRA_SUB_TITLES) ?: arrayListOf()
        val startIndex = intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, urls.lastIndex)
        currentTitle = titles.getOrElse(startIndex) { "" }

        val container = (application as SxploreApp).container
        showLiveSpeed = container.settings.showLiveSpeed
        pinnedControls = container.settings.keepControlsVisible
        captionMode = if (container.settings.aiSubtitlesEnabled) container.settings.aiSubtitleMode else "off"
        val speedMonitor = container.proxy.speedMonitor

        // Keep Wi-Fi out of power-save while streaming.
        runCatching {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= 29) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "sxplore:playback").apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(60_000)

        val p = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(DefaultDataSource.Factory(this, httpFactory))
                    .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(6))
            )
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        MIN_BUFFER_MS,
                        MAX_BUFFER_MS,
                        START_BUFFER_MS,
                        REBUFFER_BUFFER_MS,
                    )
                    .build()
            )
            .build()
        p.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
        val items = urls.mapIndexed { i, u ->
            MediaItem.Builder()
                .setUri(u)
                .setMimeType(StreamProxy.mimeOf(titles.getOrElse(i) { "" }))
                .build()
        }
        p.setMediaItems(items, startIndex, C.TIME_UNSET)
        p.repeatMode = Player.REPEAT_MODE_ALL
        p.playWhenReady = true
        p.prepare()
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (isBuffering) updateStartProgress(p)
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) everPlayed = true
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                currentTitle = titles.getOrElse(p.currentMediaItemIndex) { "" }
                selectedTextKey = "off"
                if (captionMode != "off") startCaptions(p)
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    everPlayed = false
                    if (captionMode != "off") startCaptions(p)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                com.sxplore.app.util.DebugLog.e("Player", "Playback error: ${error.errorCodeName}", error)
                errorMsg = "Playback failed: ${error.errorCodeName}\n${error.message}"
            }
        })
        player = p
        if (captionMode != "off") startCaptions(p)

        setContent {
            LaunchedEffect(Unit) {
                while (isActive) {
                    speedBps = speedMonitor.bytesPerSecond()
                    if (isBuffering) {
                        player?.let { updateStartProgress(it) }
                    }
                    val pos = player?.currentPosition ?: 0L
                    cachedPositionMs = pos
                    if (dragFraction == null) {
                        positionMs = pos
                        durationMs = (player?.duration ?: 0L).coerceAtLeast(0L)
                    }
                    // Live-caption style: show the latest cue that has started
                    // and keep it until a newer one starts.
                    val cue = captionCues.lastOrNull { it.startMs <= pos + 300 }
                    if (cue != displayedCue || captionCues.size != lastCueCount) {
                        com.sxplore.app.util.DebugLog.d(
                            "Captions",
                            "ui: cues=${captionCues.size} pos=${pos}ms showing=${cue != null}",
                        )
                        lastCueCount = captionCues.size
                    }
                    displayedCue = cue
                    delay(500)
                }
            }

            // Auto-hide unless pinned.
            LaunchedEffect(controlsVisible, pinnedControls) {
                if (controlsVisible && !pinnedControls) {
                    delay(4000)
                    controlsVisible = false
                }
            }

            MaterialTheme(colorScheme = darkColorScheme()) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = p
                                useController = false
                                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )

                    // Tap the video to toggle controls (no scrim anywhere).
                    Box(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(onTap = { controlsVisible = !controlsVisible })
                            }
                    )

                    if (controlsVisible) {
                        // ---- Top left: back + title ----
                        Row(
                            Modifier.align(Alignment.TopStart).padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = { finish() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                            }
                            Text(
                                currentTitle,
                                color = Color.White,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        // ---- Top right: subtitles / audio / repeat dropdowns ----
                        Row(
                            Modifier.align(Alignment.TopEnd).padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box {
                                IconButton(onClick = { subMenuExpanded = true }) {
                                    Icon(
                                        Icons.Filled.Subtitles, "Subtitles",
                                        Modifier.size(22.dp),
                                        tint = if (captionMode != "off") Color(0xFF64B5F6) else Color.White,
                                    )
                                }
                                DropdownMenu(expanded = subMenuExpanded, onDismissRequest = { subMenuExpanded = false }) {
                                    val textGroups = p.currentTracks.groups
                                        .filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }
                                    MenuCheckItem("Off", selectedTextKey == "off" && captionMode == "off") {
                                        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                                        selectedTextKey = "off"
                                        setCaptionMode("off", p)
                                        subMenuExpanded = false
                                    }
                                    textGroups.forEachIndexed { gi, g ->
                                        for (i in 0 until g.length) {
                                            val f = g.getTrackFormat(i)
                                            val label = f.label ?: f.language ?: "Subtitle ${i + 1}"
                                            val key = "g${gi}t$i"
                                            MenuCheckItem(label, selectedTextKey == key) {
                                                selectTrack(p, g, i)
                                                selectedTextKey = key
                                                setCaptionMode("off", p)
                                                subMenuExpanded = false
                                            }
                                        }
                                    }
                                    subTitles.forEachIndexed { i, name ->
                                        val key = "ext$i"
                                        MenuCheckItem(name, selectedTextKey == key) {
                                            applyExternalSubtitle(p, subUrls[i], name)
                                            selectedTextKey = key
                                            setCaptionMode("off", p)
                                            subMenuExpanded = false
                                        }
                                    }
                                    HorizontalDivider()
                                    MenuCheckItem("Live subtitles", captionMode == "live") {
                                        setCaptionMode("live", p); subMenuExpanded = false
                                    }
                                    MenuCheckItem("Live subtitles (translated)", captionMode == "translated") {
                                        setCaptionMode("translated", p); subMenuExpanded = false
                                    }
                                    MenuCheckItem("Live subtitles (bilingual)", captionMode == "bilingual") {
                                        setCaptionMode("bilingual", p); subMenuExpanded = false
                                    }
                                }
                            }
                            Box {
                                IconButton(onClick = { audioMenuExpanded = true }) {
                                    Icon(Icons.Filled.Audiotrack, "Audio tracks", Modifier.size(22.dp), tint = Color.White)
                                }
                                DropdownMenu(expanded = audioMenuExpanded, onDismissRequest = { audioMenuExpanded = false }) {
                                    val audioGroups = p.currentTracks.groups
                                        .filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
                                    if (audioGroups.isEmpty()) {
                                        DropdownMenuItem(text = { Text("No audio tracks") }, onClick = { audioMenuExpanded = false })
                                    }
                                    audioGroups.forEachIndexed { gi, g ->
                                        for (i in 0 until g.length) {
                                            val f = g.getTrackFormat(i)
                                            val label = f.label ?: f.language ?: "Track ${i + 1}"
                                            val key = "a${gi}t$i"
                                            MenuCheckItem(label, selectedAudioKey == key) {
                                                selectTrack(p, g, i)
                                                selectedAudioKey = key
                                                audioMenuExpanded = false
                                            }
                                        }
                                    }
                                }
                            }
                            Box {
                                IconButton(onClick = { repeatMenuExpanded = true }) {
                                    Icon(
                                        when (repeatMode) {
                                            Player.REPEAT_MODE_ONE -> Icons.Filled.RepeatOne
                                            Player.REPEAT_MODE_ALL -> Icons.Filled.Repeat
                                            else -> Icons.Filled.PlaylistPlay
                                        },
                                        "Repeat mode",
                                        Modifier.size(22.dp),
                                        tint = Color.White,
                                    )
                                }
                                DropdownMenu(expanded = repeatMenuExpanded, onDismissRequest = { repeatMenuExpanded = false }) {
                                    MenuCheckItem("Play in order", repeatMode == Player.REPEAT_MODE_OFF) {
                                        repeatMode = Player.REPEAT_MODE_OFF; p.repeatMode = repeatMode; repeatMenuExpanded = false
                                    }
                                    MenuCheckItem("Loop playlist", repeatMode == Player.REPEAT_MODE_ALL) {
                                        repeatMode = Player.REPEAT_MODE_ALL; p.repeatMode = repeatMode; repeatMenuExpanded = false
                                    }
                                    MenuCheckItem("Loop current", repeatMode == Player.REPEAT_MODE_ONE) {
                                        repeatMode = Player.REPEAT_MODE_ONE; p.repeatMode = repeatMode; repeatMenuExpanded = false
                                    }
                                }
                            }
                        }

                        // ---- Bottom control bar (no dimming scrim) ----
                        Column(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            val dur = durationMs.coerceAtLeast(1L)
                            val fraction = dragFraction ?: (positionMs.toFloat() / dur).coerceIn(0f, 1f)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    formatTime((dragFraction?.let { it * dur }?.toLong()) ?: positionMs),
                                    color = Color.White, fontSize = 12.sp,
                                )
                                Slider(
                                    value = fraction,
                                    onValueChange = { dragFraction = it },
                                    onValueChangeFinished = {
                                        dragFraction?.let { p.seekTo((it * dur).toLong()) }
                                        dragFraction = null
                                    },
                                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White,
                                        activeTrackColor = Color.White,
                                        inactiveTrackColor = Color(0x66FFFFFF),
                                    ),
                                )
                                Text(formatTime(durationMs), color = Color.White, fontSize = 12.sp)
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(onClick = { p.seekToPrevious() }) {
                                    Icon(Icons.Filled.SkipPrevious, "Previous", tint = Color.White)
                                }
                                IconButton(onClick = { p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0L)) }) {
                                    Icon(Icons.Filled.Replay10, "Rewind 10 seconds", tint = Color.White)
                                }
                                IconButton(onClick = { p.playWhenReady = !p.playWhenReady }, modifier = Modifier.size(56.dp)) {
                                    Icon(
                                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        if (isPlaying) "Pause" else "Play",
                                        Modifier.size(40.dp),
                                        tint = Color.White,
                                    )
                                }
                                IconButton(onClick = { p.seekTo(p.currentPosition + 10_000) }) {
                                    Icon(Icons.Filled.Forward10, "Forward 10 seconds", tint = Color.White)
                                }
                                IconButton(onClick = { p.seekToNext() }) {
                                    Icon(Icons.Filled.SkipNext, "Next", tint = Color.White)
                                }
                                Spacer(Modifier.weight(1f))
                                Box {
                                    TextButton(onClick = { speedMenuExpanded = true }) {
                                        Text("${playbackSpeed}×", color = Color.White, fontSize = 13.sp)
                                    }
                                    DropdownMenu(expanded = speedMenuExpanded, onDismissRequest = { speedMenuExpanded = false }) {
                                        SPEEDS.forEach { s ->
                                            MenuCheckItem("${s}×", playbackSpeed == s) {
                                                playbackSpeed = s
                                                p.setPlaybackSpeed(s)
                                                speedMenuExpanded = false
                                            }
                                        }
                                    }
                                }
                                IconButton(onClick = {
                                    pinnedControls = !pinnedControls
                                    (application as SxploreApp).container.settings.keepControlsVisible = pinnedControls
                                }) {
                                    Icon(
                                        Icons.Filled.PushPin,
                                        if (pinnedControls) "Unpin controls" else "Pin controls",
                                        Modifier.size(20.dp),
                                        tint = if (pinnedControls) Color(0xFF64B5F6) else Color.White,
                                    )
                                }
                            }
                        }
                    }

                    // Live speed badge (independent of controls visibility).
                    if (showLiveSpeed && (isBuffering || isPlaying)) {
                        Text(
                            formatSpeed(speedBps),
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 56.dp, end = 12.dp)
                                .background(Color(0x66000000), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            color = Color.White,
                            fontSize = 12.sp,
                        )
                    }

                    // Buffering overlay: progress toward playback start + speed.
                    if (isBuffering && errorMsg == null) {
                        Column(
                            Modifier
                                .align(Alignment.Center)
                                .background(Color(0x99000000), RoundedCornerShape(12.dp))
                                .padding(horizontal = 24.dp, vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(36.dp))
                            Spacer(Modifier.height(10.dp))
                            Text("Buffering… $startPct%", color = Color.White, fontSize = 14.sp)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "%.1fs / %.1fs to play".format(
                                    bufferedAheadMs / 1000.0,
                                    startTargetMs() / 1000.0,
                                ),
                                color = Color(0xFFB0BEC5),
                                fontSize = 12.sp,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(formatSpeed(speedBps), color = Color(0xFFB0BEC5), fontSize = 12.sp)
                        }
                    }

                    // AI live captions overlay, rendered per selected mode.
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = if (controlsVisible) 128.dp else 24.dp, start = 16.dp, end = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        captionStatus?.let { msg ->
                            Text(
                                msg,
                                color = Color(0xFFFFB74D),
                                fontSize = 11.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .background(Color(0x99000000), RoundedCornerShape(6.dp))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                        displayedCue?.let { cue ->
                            Column(
                                Modifier
                                    .background(Color(0x99000000), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                if (captionMode != "translated") {
                                    Text(cue.text, color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center)
                                }
                                if (captionMode == "bilingual" && cue.translation != null) {
                                    Text(cue.translation, color = Color(0xFFE0E0E0), fontSize = 13.sp, textAlign = TextAlign.Center)
                                }
                                if (captionMode == "translated") {
                                    Text(
                                        cue.translation ?: cue.text,
                                        color = Color.White, fontSize = 15.sp, textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }

                    errorMsg?.let { msg ->
                        Column(
                            Modifier.align(Alignment.Center).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(msg, color = Color.White, fontSize = 13.sp)
                            Button(onClick = {
                                errorMsg = null
                                p.prepare()
                            }, modifier = Modifier.padding(top = 12.dp)) {
                                Text("Retry")
                            }
                        }
                    }
                }
            }
        }
    }

    /** Switch caption mode; live modes (re)start the engine, off stops it. */
    private fun setCaptionMode(mode: String, p: ExoPlayer) {
        captionMode = mode
        val settings = (application as SxploreApp).container.settings
        settings.aiSubtitlesEnabled = mode != "off"
        if (mode != "off") {
            settings.aiSubtitleMode = mode
            // Avoid double subtitles: disable rendered text tracks while live.
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            startCaptions(p)
        } else {
            stopCaptions()
        }
    }

    private fun stopCaptions() {
        captionEngine?.cancel()
        captionEngine = null
        captionCues = emptyList()
        displayedCue = null
        captionStatus = null
    }

    /** (Re)start the caption engine for the current item at the current position. */
    private fun startCaptions(p: ExoPlayer) {
        captionEngine?.cancel()
        captionCues = emptyList()
        displayedCue = null
        captionStatus = null
        val container = (application as SxploreApp).container
        val settings = container.settings
        val localPath = if (settings.asrProvider == "local") {
            val name = settings.whisperLocalModel
            if (container.modelDownloader.isReady(name)) {
                container.modelDownloader.modelFile(name).absolutePath
            } else null
        } else null
        if (settings.asrProvider == "local" && localPath == null) {
            captionStatus = "AI subtitles: download a local Whisper model in Settings"
            return
        }
        val baseConfig = CaptionConfig.from(settings, localPath)
        if (baseConfig == null) {
            captionStatus = "AI subtitles: set API base URL and key in Settings"
            return
        }
        // Plain live mode never translates; translated/bilingual do when configured.
        val config = baseConfig.copy(translate = baseConfig.translate && captionMode != "live")
        if (captionMode != "live" && !config.translate) {
            captionStatus = "Translation not configured - showing original (Settings -> Translation)"
        }
        val url = urls.getOrElse(p.currentMediaItemIndex) { return }
        cachedPositionMs = p.currentPosition
        captionEngine = CaptionEngine(
            url = url,
            startMs = p.currentPosition.coerceAtLeast(0L),
            config = config,
            playbackPositionMs = { cachedPositionMs },
            onCues = { cues -> runOnUiThread { captionCues = cues } },
            onStatus = { msg ->
                com.sxplore.app.util.DebugLog.w("Captions", "status: $msg")
                runOnUiThread { captionStatus = msg.ifBlank { null } }
            },
        ).also { it.start() }
    }

    /** Attach an external subtitle file to the current item, keeping the playlist. */
    private fun applyExternalSubtitle(p: ExoPlayer, url: String, name: String) {
        val idx = p.currentMediaItemIndex
        val pos = p.currentPosition
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = when (ext) {
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            "vtt" -> MimeTypes.TEXT_VTT
            else -> MimeTypes.APPLICATION_SUBRIP
        }
        val sub = MediaItem.SubtitleConfiguration.Builder(Uri.parse(url))
            .setMimeType(mime)
            .setLabel(name)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        val item = p.getMediaItemAt(idx).buildUpon()
            .setSubtitleConfigurations(listOf(sub))
            .build()
        p.replaceMediaItem(idx, item)
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()
        p.seekTo(pos)
        p.prepare()
    }

    private fun startTargetMs(): Int = if (everPlayed) REBUFFER_BUFFER_MS else START_BUFFER_MS

    private fun updateStartProgress(p: ExoPlayer) {
        val ahead = (p.bufferedPosition - p.currentPosition).coerceAtLeast(0L)
        bufferedAheadMs = ahead
        startPct = (ahead * 100 / startTargetMs()).toInt().coerceIn(0, 100)
    }

    override fun onDestroy() {
        captionEngine?.cancel()
        captionEngine = null
        player?.release()
        player = null
        runCatching { wifiLock?.release() }
        wifiLock = null
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_URLS = "urls"
        private const val EXTRA_TITLES = "titles"
        private const val EXTRA_INDEX = "index"
        private const val EXTRA_SUB_URLS = "sub_urls"
        private const val EXTRA_SUB_TITLES = "sub_titles"

        private const val MIN_BUFFER_MS = 15_000
        private const val MAX_BUFFER_MS = 50_000
        private const val START_BUFFER_MS = 2_500
        private const val REBUFFER_BUFFER_MS = 5_000

        private val SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 2.5f, 3.0f, 4.0f, 5.0f)

        fun makeIntent(
            ctx: Context,
            urls: ArrayList<String>,
            titles: ArrayList<String>,
            index: Int,
            subUrls: ArrayList<String>,
            subTitles: ArrayList<String>,
        ): Intent = Intent(ctx, PlayerActivity::class.java).apply {
            putStringArrayListExtra(EXTRA_URLS, urls)
            putStringArrayListExtra(EXTRA_TITLES, titles)
            putExtra(EXTRA_INDEX, index)
            putStringArrayListExtra(EXTRA_SUB_URLS, subUrls)
            putStringArrayListExtra(EXTRA_SUB_TITLES, subTitles)
        }

        private fun formatTime(ms: Long): String {
            val total = (ms / 1000).coerceAtLeast(0L)
            val h = total / 3600
            val m = (total % 3600) / 60
            val s = total % 60
            return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        }
    }
}

@Composable
private fun MenuCheckItem(label: String, checked: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        onClick = onClick,
        trailingIcon = {
            if (checked) Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
        },
    )
}

private fun selectTrack(player: ExoPlayer, group: Tracks.Group, trackIndex: Int) {
    val builder = player.trackSelectionParameters.buildUpon()
        .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
    if (group.type == C.TRACK_TYPE_TEXT) {
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
    }
    player.trackSelectionParameters = builder.build()
}
