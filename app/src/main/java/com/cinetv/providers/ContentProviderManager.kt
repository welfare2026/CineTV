package com.cinetv.providers

import com.cinetv.library.MovieMerger
import com.cinetv.sources.CustomSourceManager
import com.cinetv.sources.SourceType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

/**
 * Builds provider adapters from enabled "My Sources" entries and queries them in parallel.
 * A slow or broken provider never blocks the others: each call has its own timeout and error status.
 */
class ContentProviderManager(
    sourceManager: CustomSourceManager,
    private val http: OkHttpClient,
    private val json: Json,
    scope: CoroutineScope,
) {
    val providers: StateFlow<List<ContentProvider>> = sourceManager.sources.map { list ->
        list.filter { it.enabled }.mapIndexedNotNull { index, s ->
            val priority = if (s.isDefault) -1 else index
            when (runCatching { SourceType.valueOf(s.type) }.getOrDefault(SourceType.UNKNOWN)) {
                SourceType.JELLYFIN -> s.apiKey?.let { key ->
                    JellyfinProvider("src${s.id}", s.name, priority, s.url, key, http, json)
                }
                SourceType.PUBLIC_DOMAIN_TORRENTS -> PublicDomainTorrentsProvider("src${s.id}", s.name, priority, http)
                SourceType.JSON_FEED -> JsonFeedProvider("src${s.id}", s.name, priority, s.url, s.apiKey, http, json)
                else -> null
            }
        }.sortedBy { it.priority }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    fun provider(id: String): ContentProvider? = providers.value.firstOrNull { it.id == id }

    suspend fun details(movie: com.cinetv.model.Movie): com.cinetv.model.Movie {
        val p = provider(movie.id.substringBefore(':')) ?: return movie
        return withTimeout(TIMEOUT_MS) { p.details(movie) }
    }

    suspend fun search(query: SearchQuery): AggregatedResult = fanOut { it.search(query) }

    suspend fun recentlyAdded(limit: Int = 60): AggregatedResult = fanOut { it.recentlyAdded(limit) }

    private suspend fun fanOut(call: suspend (ContentProvider) -> List<com.cinetv.model.Movie>): AggregatedResult = coroutineScope {
        val ps = providers.value
        val results = ps.map { p ->
            async {
                try {
                    val r = withTimeout(TIMEOUT_MS) { call(p) }
                    r to ProviderStatus(p.id, p.name, true, "${r.size} results", r.size)
                } catch (e: TimeoutCancellationException) {
                    emptyList<com.cinetv.model.Movie>() to ProviderStatus(p.id, p.name, false, "Timed out", 0)
                } catch (e: Exception) {
                    emptyList<com.cinetv.model.Movie>() to ProviderStatus(p.id, p.name, false, e.message ?: "Error", 0)
                }
            }
        }.awaitAll()
        AggregatedResult(MovieMerger.merge(results.map { it.first }), results.map { it.second })
    }

    private companion object { const val TIMEOUT_MS = 12_000L }
}
