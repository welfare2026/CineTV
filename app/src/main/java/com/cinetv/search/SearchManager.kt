package com.cinetv.search

import com.cinetv.data.SearchHistoryDao
import com.cinetv.data.SearchHistoryEntity
import com.cinetv.library.MovieLibraryManager
import com.cinetv.model.LibraryLanguage
import com.cinetv.model.Movie
import com.cinetv.model.libraryLanguage
import com.cinetv.providers.ContentProviderManager
import com.cinetv.providers.ProviderStatus
import com.cinetv.providers.SearchQuery
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class SearchResults(val query: SearchQuery, val movies: List<Movie>, val statuses: List<ProviderStatus>)

class SearchManager(
    private val library: MovieLibraryManager,
    private val providers: ContentProviderManager,
    private val history: SearchHistoryDao,
) {
    val recentSearches: Flow<List<String>> = history.observeRecent().map { l -> l.map { it.query } }

    private val yearToken = Regex("""^(19|20)\d{2}$""")

    /**
     * Turns free text into a structured query: "malayalam 2023 thriller drishyam" →
     * language=Malayalam, year=2023, genre=Thriller (if known), text="drishyam".
     */
    fun parse(raw: String): SearchQuery {
        var year: Int? = null
        var language: LibraryLanguage? = null
        var genre: String? = null
        val knownGenres = library.movies.value.flatMap { it.genres }.associateBy { it.lowercase() }
        val rest = mutableListOf<String>()
        for (word in raw.trim().split(Regex("\\s+")).filter { it.isNotBlank() }) {
            val w = word.lowercase()
            when {
                year == null && yearToken.matches(w) -> year = w.toInt()
                language == null && LibraryLanguage.named.any { it.displayName.lowercase() == w } ->
                    language = LibraryLanguage.named.first { it.displayName.lowercase() == w }
                genre == null && knownGenres.containsKey(w) -> genre = knownGenres[w]
                else -> rest += word
            }
        }
        return SearchQuery(rest.joinToString(" "), year, language, genre)
    }

    /** Local, instant matches from the cached catalogue (partial, case-insensitive, title or original title). */
    fun localMatches(q: SearchQuery): List<Movie> {
        val words = q.text.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        return library.movies.value.filter { m ->
            val hay = (m.title + " " + (m.originalTitle ?: "")).lowercase()
            words.all { hay.contains(it) } &&
                (q.year == null || m.year == q.year) &&
                (q.language == null || m.libraryLanguage == q.language) &&
                (q.genre == null || m.genres.any { it.equals(q.genre, true) })
        }
    }

    suspend fun search(raw: String): SearchResults {
        val q = parse(raw)
        if (raw.isNotBlank()) history.record(SearchHistoryEntity(raw.trim()))
        val remote = providers.search(q)
        library.ingest(remote.movies)
        val ids = remote.movies.map { it.id }.toSet()
        // Remote results first (fresh), then cached matches not already present.
        val combined = remote.movies.map { library.resolve(it) } +
            localMatches(q).filter { it.id !in ids }
        return SearchResults(q, combined.distinctBy { it.id }, remote.statuses)
    }

    fun suggestions(prefix: String, recent: List<String>): List<String> {
        val p = prefix.trim().lowercase()
        if (p.isEmpty()) return recent.take(8)
        val fromHistory = recent.filter { it.lowercase().startsWith(p) }
        val fromTitles = library.movies.value.map { it.title }.filter { it.lowercase().contains(p) }.sorted()
        return (fromHistory + fromTitles).distinct().take(8)
    }

    suspend fun clearHistory() = history.clear()
}
