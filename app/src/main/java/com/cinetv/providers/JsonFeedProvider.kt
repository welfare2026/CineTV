package com.cinetv.providers

import com.cinetv.model.Movie
import com.cinetv.model.libraryLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

@Serializable
private data class Feed(val movies: List<Movie> = emptyList())

/**
 * Adapter for a CineTV JSON catalogue (see README for the schema) — e.g. a file you publish
 * from your own NAS or library tool. The feed is downloaded once and cached for 10 minutes.
 */
class JsonFeedProvider(
    override val id: String,
    override val name: String,
    override val priority: Int,
    private val url: String,
    private val token: String?,
    private val http: OkHttpClient,
    private val json: Json,
) : ContentProvider {

    private val lock = Mutex()
    private var cache: List<Movie> = emptyList()
    private var fetchedAt = 0L

    private suspend fun load(): List<Movie> = lock.withLock {
        if (System.currentTimeMillis() - fetchedAt < 10 * 60_000 && cache.isNotEmpty()) return cache
        val list = withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url).apply { token?.let { header("Authorization", "Bearer $it") } }.build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                json.decodeFromString(Feed.serializer(), r.body!!.string()).movies
            }
        }
        // Namespace ids and stamp the provider on every source.
        cache = list.map { m ->
            m.copy(id = "$id:${m.id}", sources = m.sources.map { it.copy(providerId = id, providerName = name) })
        }
        fetchedAt = System.currentTimeMillis()
        cache
    }

    override suspend fun search(query: SearchQuery, limit: Int): List<Movie> {
        val words = query.text.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        return load().asSequence()
            .filter { m ->
                val hay = (m.title + " " + (m.originalTitle ?: "")).lowercase()
                words.all { hay.contains(it) }
            }
            .filter { query.year == null || it.year == query.year }
            .filter { query.language == null || it.libraryLanguage == query.language }
            .filter { g -> query.genre == null || g.genres.any { it.equals(query.genre, true) } }
            .take(limit).toList()
    }

    override suspend fun recentlyAdded(limit: Int): List<Movie> =
        load().sortedByDescending { it.addedAtEpochMs }.take(limit)

    override suspend fun resolvePlayback(source: com.cinetv.model.MediaSource): PlaybackRequest =
        PlaybackRequest(source.url, token?.let { mapOf("Authorization" to "Bearer $it") } ?: emptyMap())
}
