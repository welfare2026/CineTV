package com.cinetv.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.*
import com.cinetv.ServiceLocator
import com.cinetv.library.FilterEngine
import com.cinetv.library.SavedFilter
import com.cinetv.locator
import com.cinetv.model.LibraryLanguage
import com.cinetv.model.Movie
import com.cinetv.model.ResolutionClass
import com.cinetv.model.libraryLanguage
import com.cinetv.ui.components.EmptyState
import com.cinetv.ui.components.MovieRow
import com.cinetv.ui.theme.CineBackground
import com.cinetv.ui.theme.CineMuted
import com.cinetv.ui.theme.CineRed
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.cinetv.ui.components.Button

data class HomeRow(val title: String, val movies: List<Movie>, val progress: Map<String, Float> = emptyMap())

data class HomeState(
    val rows: List<HomeRow> = emptyList(),
    val savedFilters: List<SavedFilter> = emptyList(),
    val hasProviders: Boolean = false,
)

class HomeViewModel(private val loc: ServiceLocator) : ViewModel() {

    val state: StateFlow<HomeState> = combine(
        loc.library.movies, loc.library.favorites, loc.library.progress, loc.library.savedFilters, loc.providers.providers,
    ) { movies, favs, progress, filters, providers ->
        HomeState(buildRows(movies, favs, progress), filters, providers.isNotEmpty())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState())

    fun refresh() = viewModelScope.launch { loc.library.refresh() }

    private fun buildRows(
        movies: List<Movie>,
        favs: Set<String>,
        progress: List<com.cinetv.data.PlaybackProgressEntity>,
    ): List<HomeRow> {
        val byId = movies.associateBy { it.id }
        val pct = progress.associate { it.movieId to it.positionMs.toFloat() / it.durationMs.coerceAtLeast(1) }
        val continueWatching = progress.filter { val p = pct[it.movieId] ?: 0f; p in 0.03f..0.95f }.mapNotNull { byId[it.movieId] }
        val recent = movies.sortedByDescending { it.addedAtEpochMs }

        // Recommendations: genres you've watched or favourited, excluding what you've already started.
        val tasteGenres = (progress.mapNotNull { byId[it.movieId] } + favs.mapNotNull { byId[it] })
            .flatMap { it.genres }.groupingBy { it.lowercase() }.eachCount()
        val seen = progress.map { it.movieId }.toSet()
        val recommended = if (tasteGenres.isEmpty()) emptyList() else movies
            .filter { it.id !in seen }
            .map { m -> m to m.genres.sumOf { tasteGenres[it.lowercase()] ?: 0 } }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<Movie, Int>> { it.second }.thenByDescending { it.first.year ?: 0 })
            .map { it.first }

        val rows = mutableListOf(
            HomeRow("Continue Watching", continueWatching, pct),
            HomeRow("Recently Added", recent.take(30)),
            HomeRow("Recommended for You", recommended.take(30)),
            HomeRow("4K UHD Movies (2160p)", recent.filter { FilterEngine.inResolution(it, ResolutionClass.UHD_2160) }),
            HomeRow("Full HD Movies (1080p)", recent.filter { FilterEngine.inResolution(it, ResolutionClass.FHD_1080) }),
        )
        LibraryLanguage.named.forEach { lang ->
            rows += HomeRow("${lang.displayName} Movies", recent.filter { it.libraryLanguage == lang })
        }
        rows += HomeRow("Other Languages", recent.filter { it.libraryLanguage == LibraryLanguage.OTHER })
        rows += HomeRow("Dolby Atmos Movies", recent.filter(FilterEngine::hasAtmos))
        rows += HomeRow("5.1 Surround Sound Movies", recent.filter(FilterEngine::hasSurround))
        rows += HomeRow("Favorites", favs.mapNotNull { byId[it] })
        return rows.filter { it.movies.isNotEmpty() }
    }
}

@Composable
fun HomeScreen(
    onOpenMovie: (Movie) -> Unit,
    onSearch: () -> Unit,
    onFilters: (SavedFilter?) -> Unit,
    onSettings: () -> Unit,
    onSources: () -> Unit,
) {
    val loc = LocalContext.current.locator
    val vm: HomeViewModel = viewModel { HomeViewModel(loc) }
    val state by vm.state.collectAsStateWithLifecycle()
    val refreshing by loc.library.refreshing.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxSize().background(CineBackground), contentPadding = PaddingValues(bottom = 48.dp)) {
        item {
            Column(Modifier.padding(top = 24.dp, bottom = 8.dp)) {
                Text("CINETV", style = MaterialTheme.typography.headlineMedium, color = CineRed, modifier = Modifier.padding(start = 48.dp, bottom = 10.dp))
                // Scrolls sideways on narrow phone screens.
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 48.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Button(onClick = onSearch) { Text("Search") }
                    Button(onClick = { onFilters(null) }) { Text("Filters") }
                    Button(onClick = onSources) { Text("My Sources") }
                    Button(onClick = { vm.refresh() }) { Text(if (refreshing) "Refreshing…" else "Refresh") }
                    Button(onClick = onSettings) { Text("Settings") }
                }
            }
        }
        if (!state.hasProviders && state.rows.isEmpty()) {
            item {
                EmptyState(
                    "No sources yet",
                    "Add your Jellyfin server or a CineTV catalogue feed in My Sources to fill your library.",
                    "Open My Sources", onSources,
                )
            }
        }
        items(state.rows, key = { it.title }) { row ->
            MovieRow(row.title, row.movies, onOpenMovie, row.progress)
        }
        if (state.savedFilters.isNotEmpty()) {
            item {
                Column(Modifier.padding(vertical = 10.dp)) {
                    Text("Saved Filters", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 48.dp, bottom = 10.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(state.savedFilters, key = { it.id }) { f ->
                            Button(onClick = { onFilters(f) }) {
                                Column {
                                    Text(f.name)
                                    Text(f.spec.describe(), style = MaterialTheme.typography.bodyMedium, color = CineMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
