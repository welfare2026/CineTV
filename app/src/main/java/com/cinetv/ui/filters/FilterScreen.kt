package com.cinetv.ui.filters

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.*
import com.cinetv.library.AudioFilter
import com.cinetv.library.FilterEngine
import com.cinetv.library.FilterSpec
import com.cinetv.library.SavedFilter
import com.cinetv.locator
import com.cinetv.model.AudioCodec
import com.cinetv.model.HdrFormat
import com.cinetv.model.LibraryLanguage
import com.cinetv.model.Movie
import com.cinetv.model.ResolutionClass
import com.cinetv.ui.components.MovieCard
import com.cinetv.ui.theme.CineBackground
import com.cinetv.ui.theme.CineMuted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.cinetv.ui.components.Button
import com.cinetv.ui.components.FilterChip

@Composable
fun FilterScreen(initial: SavedFilter?, onOpenMovie: (Movie) -> Unit) {
    val loc = LocalContext.current.locator
    val scope = rememberCoroutineScope()
    val movies by loc.library.movies.collectAsStateWithLifecycle()
    val favorites by loc.library.favorites.collectAsStateWithLifecycle()
    val saved by loc.library.savedFilters.collectAsStateWithLifecycle()

    var spec by remember { mutableStateOf(initial?.spec ?: FilterSpec()) }
    var restored by remember { mutableStateOf(initial != null) }
    // Remember last selected filters.
    LaunchedEffect(Unit) {
        if (!restored) { spec = loc.prefs.preferences.first().lastFilter; restored = true }
    }
    LaunchedEffect(spec, restored) { if (restored) loc.prefs.setLastFilter(spec) }

    val matches = remember(movies, spec, favorites) { FilterEngine.apply(movies, spec, favorites).sortedByDescending { it.addedAtEpochMs } }
    val genres = remember(movies) { movies.flatMap { it.genres }.distinctBy { it.lowercase() }.sorted() }
    var message by remember { mutableStateOf<String?>(null) }

    fun <T> Set<T>.toggle(v: T) = if (v in this) this - v else this + v

    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp),
        modifier = Modifier.fillMaxSize().background(CineBackground),
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Filters", style = MaterialTheme.typography.headlineMedium)
                    Text("${matches.size} movies match · ${spec.describe()}", color = CineMuted, modifier = Modifier.padding(top = 8.dp))
                }
                ChipRow("Language", LibraryLanguage.entries) { l ->
                    FilterChip(selected = l in spec.languages, onClick = { spec = spec.copy(languages = spec.languages.toggle(l)) }) { Text(l.displayName.removeSuffix(" languages")) }
                }
                ChipRow("Resolution", listOf(null, ResolutionClass.UHD_2160, ResolutionClass.FHD_1080)) { r ->
                    FilterChip(selected = spec.resolution == r, onClick = { spec = spec.copy(resolution = r) }) { Text(r?.label ?: "Any") }
                }
                ChipRow("Audio", AudioFilter.entries) { a ->
                    FilterChip(selected = spec.audio == a, onClick = { spec = spec.copy(audio = a) }) { Text(a.label) }
                }
                ChipRow("Audio codec", listOf(AudioCodec.EAC3, AudioCodec.AC3, AudioCodec.DTS, AudioCodec.DTS_HD, AudioCodec.TRUEHD, AudioCodec.AAC)) { c ->
                    FilterChip(selected = c in spec.audioCodecs, onClick = { spec = spec.copy(audioCodecs = spec.audioCodecs.toggle(c)) }) { Text(c.label) }
                }
                ChipRow("HDR", listOf(HdrFormat.DOLBY_VISION, HdrFormat.HDR10, HdrFormat.HDR10_PLUS, HdrFormat.HLG)) { h ->
                    FilterChip(selected = h in spec.hdr, onClick = { spec = spec.copy(hdr = spec.hdr.toggle(h)) }) { Text(h.label) }
                }
                if (genres.isNotEmpty()) ChipRow("Genre", genres) { g ->
                    FilterChip(selected = g in spec.genres, onClick = { spec = spec.copy(genres = spec.genres.toggle(g)) }) { Text(g) }
                }
                ChipRow("Release year", listOf(null, 2020, 2010, 2000, 1990)) { from ->
                    val label = from?.let { "${it}s" } ?: "Any"
                    val selected = spec.yearFrom == from && spec.yearTo == from?.plus(9)
                    FilterChip(selected = if (from == null) spec.yearFrom == null else selected,
                        onClick = { spec = spec.copy(yearFrom = from, yearTo = from?.plus(9)) }) { Text(label) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState())) {
                    FilterChip(selected = spec.favoritesOnly, onClick = { spec = spec.copy(favoritesOnly = !spec.favoritesOnly) }) { Text("Favorites only") }
                    FilterChip(selected = spec.includeAudioLanguages, onClick = { spec = spec.copy(includeAudioLanguages = !spec.includeAudioLanguages) }) { Text("Include dubbed audio") }
                    Button(onClick = { spec = FilterSpec() }) { Text("Clear All") }
                    Button(enabled = !spec.isEmpty, onClick = {
                        scope.launch {
                            if (saved.any { it.spec == spec }) message = "This filter is already saved"
                            else { loc.library.saveFilter(spec.describe(), spec); message = "Saved \"${spec.describe()}\"" }
                        }
                    }) { Text("Save Filter") }
                }
                message?.let { Text(it, color = CineMuted) }
                if (saved.isNotEmpty()) {
                    Text("Saved filters", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(saved, key = { it.id }) { f ->
                            FilterChip(selected = f.spec == spec, onClick = { spec = f.spec }) { Text(f.name) }
                        }
                    }
                    saved.firstOrNull { it.spec == spec }?.let { current ->
                        Button(onClick = { scope.launch { loc.library.deleteFilter(current); message = "Deleted \"${current.name}\"" } }) { Text("Delete this saved filter") }
                    }
                }
            }
        }
        items(matches, key = { it.id }) { m -> MovieCard(m, onClick = { onOpenMovie(m) }) }
    }
}

@Composable
private fun <T> ChipRow(label: String, values: List<T>, chip: @Composable (T) -> Unit) {
    Row {
        Text(label, color = CineMuted, modifier = Modifier.width(130.dp).padding(top = 8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(values) { chip(it) } }
    }
}
