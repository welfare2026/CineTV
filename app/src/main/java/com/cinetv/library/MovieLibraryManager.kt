package com.cinetv.library

import com.cinetv.data.AppDatabase
import com.cinetv.data.CachedMovieEntity
import com.cinetv.data.FavoriteEntity
import com.cinetv.data.PlaybackProgressEntity
import com.cinetv.data.SavedFilterEntity
import com.cinetv.model.Movie
import com.cinetv.providers.ContentProviderManager
import com.cinetv.providers.ProviderStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

data class SavedFilter(val id: Long, val name: String, val spec: FilterSpec)

/** Owns the merged movie catalogue, favorites, playback progress and saved filters. */
class MovieLibraryManager(
    private val db: AppDatabase,
    private val json: Json,
    private val providers: ContentProviderManager,
    private val scope: CoroutineScope,
) {
    private val _movies = MutableStateFlow<Map<String, Movie>>(emptyMap())
    val movies: StateFlow<List<Movie>> = _movies.map { it.values.toList() }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _statuses = MutableStateFlow<List<ProviderStatus>>(emptyList())
    val providerStatuses: StateFlow<List<ProviderStatus>> = _statuses.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    val favorites: StateFlow<Set<String>> = db.favorites().observeIds().map { it.toSet() }
        .stateIn(scope, SharingStarted.Eagerly, emptySet())

    val progress: Flow<List<PlaybackProgressEntity>> = db.progress().observeAll()

    val savedFilters: StateFlow<List<SavedFilter>> = db.savedFilters().observeAll().map { list ->
        list.mapNotNull { e ->
            runCatching { SavedFilter(e.id, e.name, json.decodeFromString(FilterSpec.serializer(), e.specJson)) }.getOrNull()
        }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    init {
        scope.launch {
            val cached = db.movieCache().all().mapNotNull {
                runCatching { json.decodeFromString(Movie.serializer(), it.json) }.getOrNull()
            }
            if (_movies.value.isEmpty()) _movies.value = cached.associateBy { it.id }
            refresh()
        }
        // Re-query whenever the set of enabled providers changes.
        scope.launch { providers.providers.collect { if (it.isNotEmpty()) refresh() } }
    }

    fun movie(id: String): Movie? = _movies.value[id]

    /** Finds the catalogue entry a provider result was merged into (ids differ across providers). */
    fun resolve(m: Movie): Movie = _movies.value[m.id]
        ?: MovieMerger.key(m).let { k -> _movies.value.values.firstOrNull { MovieMerger.key(it) == k } }
        ?: m

    suspend fun refresh() {
        if (providers.providers.value.isEmpty()) return
        _refreshing.value = true
        try {
            val result = providers.recentlyAdded(100)
            _statuses.value = result.statuses
            ingest(result.movies)
        } finally {
            _refreshing.value = false
        }
    }

    /** Adds provider results (search or browse) to the catalogue and cache. */
    suspend fun ingest(list: List<Movie>) {
        if (list.isEmpty()) return
        // Merge with what we already have so sources from several providers accumulate.
        val merged = MovieMerger.merge(listOf(_movies.value.values.toList(), list))
        _movies.value = merged.associateBy { it.id }
        db.movieCache().upsertAll(list.map {
            CachedMovieEntity(it.id, json.encodeToString(Movie.serializer(), it), it.addedAtEpochMs)
        })
        db.movieCache().prune(System.currentTimeMillis() - 30L * 24 * 3600_000)
    }

    /** Loads full details (poster, description, links) for a movie that came from a list page. */
    suspend fun loadDetails(id: String) {
        val m = movie(id) ?: return
        ingest(listOf(providers.details(m)))
    }

    suspend fun toggleFavorite(id: String) {
        if (id in favorites.value) db.favorites().remove(id) else db.favorites().add(FavoriteEntity(id))
    }

    suspend fun saveProgress(movieId: String, sourceId: String, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0) return
        db.progress().upsert(PlaybackProgressEntity(movieId, sourceId, positionMs, durationMs))
    }

    suspend fun progressFor(movieId: String) = db.progress().get(movieId)
    suspend fun clearWatchHistory() = db.progress().clear()

    suspend fun saveFilter(name: String, spec: FilterSpec) =
        db.savedFilters().insert(SavedFilterEntity(name = name, specJson = json.encodeToString(FilterSpec.serializer(), spec)))

    suspend fun deleteFilter(f: SavedFilter) =
        db.savedFilters().delete(SavedFilterEntity(id = f.id, name = f.name, specJson = ""))
}
