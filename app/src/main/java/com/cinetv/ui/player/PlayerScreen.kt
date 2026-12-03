package com.cinetv.ui.player

import android.net.Uri
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.PlayerView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.cinetv.data.UserPreferences
import com.cinetv.locator
import com.cinetv.media.AudioTrackDetector
import com.cinetv.model.AudioCodec
import com.cinetv.model.AudioStream
import com.cinetv.providers.PlaybackRequest
import com.cinetv.ui.components.EmptyState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.cinetv.ui.components.Button

private fun codecFromMime(mime: String?): AudioCodec = when (mime) {
    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> AudioCodec.EAC3
    MimeTypes.AUDIO_AC3 -> AudioCodec.AC3
    MimeTypes.AUDIO_TRUEHD -> AudioCodec.TRUEHD
    MimeTypes.AUDIO_DTS -> AudioCodec.DTS
    MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS -> AudioCodec.DTS_HD
    MimeTypes.AUDIO_AAC -> AudioCodec.AAC
    MimeTypes.AUDIO_OPUS -> AudioCodec.OPUS
    MimeTypes.AUDIO_FLAC -> AudioCodec.FLAC
    MimeTypes.AUDIO_MPEG -> AudioCodec.MP3
    else -> AudioCodec.OTHER
}

private val RETRYABLE = setOf(
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
)

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(movieId: String, sourceId: String, onExit: () -> Unit) {
    val context = LocalContext.current
    val loc = context.locator
    val movie = remember { loc.library.movie(movieId) }
    val source = movie?.sources?.firstOrNull { it.id == sourceId }
    if (movie == null || source == null) {
        EmptyState("Can't play this title", "The source is no longer available.", "Back", onExit)
        return
    }

    var error by remember { mutableStateOf<String?>(null) }
    var audioNote by remember { mutableStateOf<String?>(null) }
    var retries by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    val player = remember {
        ExoPlayer.Builder(context)
            .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
            .setTrackSelector(DefaultTrackSelector(context))
            .build()
    }

    fun saveProgress() {
        val pos = player.currentPosition
        val dur = player.duration
        if (dur > 0 && pos > 0) loc.appScope.launch { loc.library.saveProgress(movieId, sourceId, pos, dur) }
    }

    DisposableEffect(player) {
        var autoAudioApplied = false
        var prefsSnapshot = UserPreferences()
        scope.launch { prefsSnapshot = loc.prefs.preferences.first() }

        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                if (autoAudioApplied) return // never override a manual choice made from the track menu
                val groups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                if (groups.isEmpty()) return
                val streams = groups.flatMapIndexed { gi, g ->
                    (0 until g.length).filter { g.isTrackSupported(it, true) }.map { ti ->
                        val f = g.getTrackFormat(ti)
                        AudioStream(
                            index = gi * 1000 + ti,
                            codec = codecFromMime(f.sampleMimeType),
                            channels = f.channelCount, // real channel count from the container/decoder
                            language = f.language,
                            title = f.label,
                            isAtmos = f.sampleMimeType == MimeTypes.AUDIO_E_AC3_JOC,
                            isDefault = (f.selectionFlags and C.SELECTION_FLAG_DEFAULT) != 0,
                        )
                    }
                }
                val choice = AudioTrackDetector.selectBest(
                    streams, loc.device.audio, prefsSnapshot.preferredAudioLanguage, prefsSnapshot.preferSurround,
                ) ?: return
                autoAudioApplied = true
                val g = groups[choice.stream.index / 1000]
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, choice.stream.index % 1000))
                    .build()
                audioNote = "Audio: ${choice.reason}"
            }

            override fun onPlayerError(e: PlaybackException) {
                if (e.errorCode in RETRYABLE && retries < 3) {
                    retries++
                    error = null
                    audioNote = "Connection lost – retrying ($retries/3)…"
                    scope.launch { delay(3_000L * retries); player.prepare(); player.play() }
                } else {
                    error = when (e.errorCode) {
                        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "This device can't decode this file's video or audio format. Try another source."
                        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "The server refused the stream (check the source's API key in My Sources)."
                        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "The file was not found on the source."
                        else -> "Playback failed: ${e.errorCodeName}"
                    }
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) retries = 0
                if (state == Player.STATE_ENDED) saveProgress()
            }
        }
        player.addListener(listener)
        onDispose {
            saveProgress()
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player) {
        val prefs = loc.prefs.preferences.first()
        val request = runCatching { loc.providers.provider(source.providerId)?.resolvePlayback(source) }.getOrNull()
            ?: PlaybackRequest(source.url)
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(request.headers)
        val factory = DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http))

        val subtitles = source.subtitles.filter { it.isExternal && it.url != null }.map { s ->
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(s.url))
                .setMimeType(s.mimeType ?: MimeTypes.APPLICATION_SUBRIP)
                .setLanguage(s.language)
                .setLabel(s.title)
                .build()
        }
        val item = MediaItem.Builder().setUri(request.uri).setSubtitleConfigurations(subtitles).build()

        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(prefs.preferredAudioLanguage)
            .setPreferredTextLanguage(prefs.preferredSubtitleLanguage)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !prefs.subtitlesEnabled)
            .build()
        player.setMediaSource(factory.createMediaSource(item))

        if (prefs.resumePlayback) {
            loc.library.progressFor(movieId)
                ?.takeIf { it.sourceId == sourceId && it.positionMs < it.durationMs * 0.95 }
                ?.let { player.seekTo(it.positionMs) }
        }
        player.prepare()
        player.playWhenReady = true

        while (isActive) {
            delay(10_000)
            if (player.isPlaying) saveProgress()
        }
    }

    LaunchedEffect(audioNote) { if (audioNote != null) { delay(5_000); audioNote = null } }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    this.player = player
                    useController = true
                    controllerShowTimeoutMs = 4_000
                    setShowSubtitleButton(true)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    keepScreenOn = true
                    isFocusable = true
                    requestFocus()
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        audioNote?.let {
            Text(
                it,
                modifier = Modifier.align(Alignment.TopEnd).padding(32.dp)
                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(6.dp)).padding(12.dp),
                style = MaterialTheme.typography.bodyMedium, color = Color.White,
            )
        }
        error?.let {
            Column(
                Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(10.dp)).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(it, style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { error = null; retries = 0; player.prepare(); player.play() }) { Text("Retry") }
                    Button(onClick = onExit) { Text("Back") }
                }
            }
        }
    }
}
