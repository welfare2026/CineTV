package com.cinetv.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.*
import coil.compose.AsyncImage
import com.cinetv.data.UserPreferences
import com.cinetv.locator
import com.cinetv.media.AudioTrackDetector
import com.cinetv.media.DeviceCapabilities
import com.cinetv.model.*
import com.cinetv.ranking.RankedSource
import com.cinetv.ranking.SourceRankingEngine
import com.cinetv.ui.components.EmptyState
import com.cinetv.ui.theme.CineBackground
import com.cinetv.ui.theme.CineMuted
import kotlinx.coroutines.launch
import com.cinetv.ui.components.Button
import com.cinetv.ui.components.ListItem

@Composable
fun DetailScreen(movieId: String, onPlay: (Movie, MediaSource) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val loc = context.locator
    val movies by loc.library.movies.collectAsStateWithLifecycle()
    val favorites by loc.library.favorites.collectAsStateWithLifecycle()
    val prefs by loc.prefs.preferences.collectAsStateWithLifecycle(UserPreferences())
    val scope = rememberCoroutineScope()
    val movie = movies.firstOrNull { it.id == movieId }

    if (movie == null) {
        EmptyState("Movie not found", "It may have been removed from its source.", "Back", onBack)
        return
    }

    val ranked: List<RankedSource> = remember(movie, prefs) {
        SourceRankingEngine.rank(movie.sources, prefs.ranking, loc.device, DeviceCapabilities.bandwidthKbps(context))
    }
    val auto = prefs.autoSourceSelection
    val best = ranked.firstOrNull()
    val showList = ranked.size > 1 || (!auto && ranked.isNotEmpty())
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(best != null) { if (best != null && auto) runCatching { playFocus.requestFocus() } }

    Box(Modifier.fillMaxSize().background(CineBackground)) {
        movie.backdropUrl?.let {
            AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(CineBackground, CineBackground.copy(alpha = 0.85f), Color.Transparent))))

        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 56.dp), contentPadding = PaddingValues(vertical = 40.dp)) {
            item {
                Text(movie.title, style = MaterialTheme.typography.displaySmall)
                if (movie.originalTitle != null && movie.originalTitle != movie.title) {
                    Text(movie.originalTitle, style = MaterialTheme.typography.titleMedium, color = CineMuted)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    listOfNotNull(
                        movie.year?.toString(),
                        movie.libraryLanguage.takeIf { it != LibraryLanguage.OTHER }?.displayName
                            ?.let { if (movie.originalLanguageInferred) "$it (from audio)" else it },
                        movie.durationMinutes?.let { "${it / 60}h ${it % 60}m" },
                        movie.genres.take(3).joinToString(", ").ifEmpty { null },
                    ).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodyLarge, color = CineMuted,
                )
                Spacer(Modifier.height(14.dp))
                movie.overview?.let { Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(), maxLines = 5) }
                Spacer(Modifier.height(16.dp))
                best?.let { TechInfo(movie, it) }
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (best != null && auto) {
                        Button(onClick = { onPlay(movie, best.source) }, modifier = Modifier.focusRequester(playFocus)) { Text("▶  Play") }
                    }
                    Button(onClick = { scope.launch { loc.library.toggleFavorite(movie.id) } }) {
                        Text(if (movie.id in favorites) "★  In Favorites" else "☆  Add to Favorites")
                    }
                }
                if (auto) best?.let {
                    Spacer(Modifier.height(10.dp))
                    Text("Auto-selected: ${it.summary}", style = MaterialTheme.typography.bodyMedium, color = CineMuted)
                }
                if (showList) {
                    Spacer(Modifier.height(28.dp))
                    Text("Choose a source", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                }
            }
            if (showList) items(ranked, key = { it.source.providerId + it.source.id }) { r ->
                ListItem(
                    selected = false,
                    onClick = { onPlay(movie, r.source) },
                    headlineContent = { Text(r.source.providerName.ifEmpty { "Source" } + "  " + r.source.label) },
                    supportingContent = { Text(r.summary, color = if (r.compatible) CineMuted else Color(0xFFFF8A80)) },
                    modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun TechInfo(movie: Movie, r: RankedSource) {
    val s = r.source
    val v = s.video
    val audioLangs = movie.audioLanguages.map { code -> LibraryLanguage.fromCode(code).takeIf { it != LibraryLanguage.OTHER }?.displayName ?: code }
    val subs = movie.sources.flatMap { it.subtitles }.mapNotNull { it.language }.distinct()
    val lines = listOfNotNull(
        "Video" to listOfNotNull(
            r.resolution?.label?.let { if (s.metadataVerified) it else "$it (unverified)" },
            v?.let { "${it.width}×${it.height}" }, v?.codec?.label, v?.hdr?.label,
        ).joinToString(" · "),
        r.audioChoice?.let { "Audio" to AudioTrackDetector.describe(it.stream) },
        "Audio tracks" to s.audio.joinToString(", ") { a ->
            (LibraryLanguage.fromCode(a.language).takeIf { it != LibraryLanguage.OTHER }?.displayName ?: a.language ?: "Unknown") +
                " " + AudioTrackDetector.channelLayout(a.channels)
        }.ifEmpty { "Unknown" },
        "Audio languages" to audioLangs.joinToString(", ").ifEmpty { "Unknown" },
        "Subtitles" to if (subs.isEmpty()) (if (movie.hasSubtitles) "Available" else "None") else subs.joinToString(", "),
    )
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        lines.forEach { (k, value) ->
            Row {
                Text("$k: ", style = MaterialTheme.typography.bodyMedium, color = CineMuted, modifier = Modifier.width(150.dp))
                Text(value, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
