package com.cinetv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.*
import coil.compose.AsyncImage
import com.cinetv.library.FilterEngine
import com.cinetv.model.Movie
import com.cinetv.model.ResolutionClass
import com.cinetv.ui.theme.BadgeGold
import com.cinetv.ui.theme.CineMuted
import com.cinetv.ui.theme.CineRed
import com.cinetv.ui.theme.CineSurface

@Composable
fun Badge(text: String, color: Color = Color.Black.copy(alpha = 0.75f), textColor: Color = Color.White) {
    Box(
        Modifier.clip(RoundedCornerShape(4.dp)).background(color).padding(horizontal = 6.dp, vertical = 2.dp),
    ) { Text(text, style = MaterialTheme.typography.labelMedium, color = textColor) }
}

@Composable
fun MovieCard(movie: Movie, onClick: () -> Unit, modifier: Modifier = Modifier, progress: Float? = null) {
    Column(modifier.width(150.dp)) {
        Card(
            onClick = onClick,
            modifier = Modifier.width(150.dp).aspectRatio(2f / 3f),
            scale = CardDefaults.scale(focusedScale = 1.08f),
            border = CardDefaults.border(
                focusedBorder = Border(androidx.compose.foundation.BorderStroke(3.dp, Color.White)),
            ),
        ) {
            Box(Modifier.fillMaxSize().background(CineSurface)) {
                if (movie.posterUrl != null) {
                    AsyncImage(
                        model = movie.posterUrl,
                        contentDescription = movie.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(movie.title, Modifier.align(Alignment.Center).padding(8.dp), style = MaterialTheme.typography.titleMedium)
                }
                Row(Modifier.align(Alignment.TopStart).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (FilterEngine.posterBadge(movie)) {
                        ResolutionClass.UHD_2160 -> Badge("4K", BadgeGold, Color.Black)
                        ResolutionClass.FHD_1080 -> Badge("1080p")
                        else -> {}
                    }
                }
                Row(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                    when {
                        FilterEngine.hasAtmos(movie) -> Badge("ATMOS")
                        FilterEngine.hasSurround(movie) -> Badge("5.1")
                    }
                }
                if (progress != null) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.DarkGray)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(CineRed))
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(movie.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        Text(listOfNotNull(movie.year?.toString(), movie.genres.firstOrNull()).joinToString(" · "),
            maxLines = 1, style = MaterialTheme.typography.bodyMedium, color = CineMuted)
    }
}

@Composable
fun MovieRow(
    title: String,
    movies: List<Movie>,
    onOpen: (Movie) -> Unit,
    progress: Map<String, Float> = emptyMap(),
) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 48.dp, bottom = 10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(movies, key = { it.id }) { m -> MovieCard(m, onClick = { onOpen(m) }, progress = progress[m.id]) }
        }
    }
}

@Composable
fun EmptyState(title: String, body: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge, color = CineMuted)
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction) { Text(action) }
        }
    }
}
