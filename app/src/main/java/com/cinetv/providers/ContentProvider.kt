package com.cinetv.providers

import com.cinetv.model.LibraryLanguage
import com.cinetv.model.MediaSource
import com.cinetv.model.Movie

data class SearchQuery(
    val text: String,
    val year: Int? = null,
    val language: LibraryLanguage? = null,
    val genre: String? = null,
)

data class PlaybackRequest(
    val uri: String,
    val headers: Map<String, String> = emptyMap(),
)

/** One adapter per supported API. Adapters live in this package and never touch UI code. */
interface ContentProvider {
    val id: String
    val name: String
    val priority: Int

    suspend fun search(query: SearchQuery, limit: Int = 60): List<Movie>
    suspend fun recentlyAdded(limit: Int = 60): List<Movie>
    /** Fills in details that list pages don't include (poster, description, links). */
    suspend fun details(movie: Movie): Movie = movie
    suspend fun resolvePlayback(source: MediaSource): PlaybackRequest = PlaybackRequest(source.url)
}

data class ProviderStatus(val providerId: String, val name: String, val ok: Boolean, val message: String, val count: Int)

data class AggregatedResult(val movies: List<Movie>, val statuses: List<ProviderStatus>)
