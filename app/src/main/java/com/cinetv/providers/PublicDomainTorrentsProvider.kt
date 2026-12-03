package com.cinetv.providers

import com.cinetv.model.MediaSource
import com.cinetv.model.Movie
import com.cinetv.model.SourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Adapter for publicdomaintorrents.info — a catalogue of public-domain films.
 * Lists come from the category pages; poster, description and .torrent links come from each movie page
 * (fetched lazily, a few at a time, and cached).
 */
class PublicDomainTorrentsProvider(
    override val id: String,
    override val name: String,
    override val priority: Int,
    private val http: OkHttpClient,
) : ContentProvider {

    private val base = "https://www.publicdomaintorrents.info"
    private val categories = mapOf(
        "action" to "Action", "animation" to "Animation", "comedy" to "Comedy", "drama" to "Drama",
        "exploitation" to "Exploitation", "family" to "Family", "horror" to "Horror", "martialarts" to "Martial Arts",
        "musicals" to "Musical", "mystery" to "Mystery", "scifi" to "Sci-Fi", "serial" to "Serial",
        "war" to "War", "westerns" to "Western",
    )

    private data class Entry(val siteId: String, val title: String, val genres: MutableSet<String>)

    private val lock = Mutex()
    private var catalogue: Map<String, Entry> = emptyMap()
    private var loadedAt = 0L
    private val details = ConcurrentHashMap<String, Movie>()
    private val pageLimit = Semaphore(4) // be polite to the site

    private val movieLink = Regex("""href\s*=\s*["']?[^"'>]*nshowmovie\.html\?movieid=(\d+)["']?[^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val torrentLink = Regex("""href\s*=\s*["']([^"']*btdownload\.php\?type=torrent&(?:amp;)?file=([^"'&]+))["'][^>]*>(.*?)</a>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val poster = Regex("""src\s*=\s*["']([^"']*grabs/[^"']+)["']""", RegexOption.IGNORE_CASE)
    private val sizeMb = Regex("""(\d+(?:\.\d+)?)\s*MB""", RegexOption.IGNORE_CASE)

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).header("User-Agent", "CineTV/0.1 (Android TV)").build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body!!.string()
        }
    }

    private suspend fun load(): Map<String, Entry> = lock.withLock {
        if (catalogue.isNotEmpty() && System.currentTimeMillis() - loadedAt < 24 * 3600_000L) return catalogue
        val result = LinkedHashMap<String, Entry>()
        fun add(html: String, genre: String?) {
            movieLink.findAll(html).forEach { m ->
                val title = clean(m.groupValues[2])
                if (title.isBlank()) return@forEach
                val e = result.getOrPut(m.groupValues[1]) { Entry(m.groupValues[1], title, mutableSetOf()) }
                genre?.let { e.genres += it }
            }
        }
        coroutineScope {
            val all = async { runCatching { get("$base/nshowcat.html?category=ALL") }.getOrNull() }
            val perCat = categories.map { (code, label) ->
                async { pageLimit.withPermit { runCatching { get("$base/nshowcat.html?category=$code") }.getOrNull() } to label }
            }.awaitAll()
            all.await()?.let { add(it, null) } ?: if (perCat.all { it.first == null }) throw IOException("Site unreachable") else Unit
            perCat.forEach { (html, label) -> html?.let { add(it, label) } }
        }
        catalogue = result
        loadedAt = System.currentTimeMillis()
        result
    }

    private fun basicMovie(e: Entry, addedRank: Int = 0) = details["$id:${e.siteId}"] ?: Movie(
        id = "$id:${e.siteId}",
        title = e.title,
        genres = e.genres.sorted(),
        addedAtEpochMs = addedRank.toLong(),
    )

    /** Fetches poster, description and torrent links for a movie page (cached). */
    private suspend fun detailed(e: Entry, addedRank: Long = 0): Movie {
        details["$id:${e.siteId}"]?.let { return it }
        val html = pageLimit.withPermit { get("$base/nshowmovie.html?movieid=${e.siteId}") }
        val torrents = torrentLink.findAll(html).map { m ->
            val href = m.groupValues[1].replace("&amp;", "&")
            val file = java.net.URLDecoder.decode(m.groupValues[2], "UTF-8")
            val text = clean(m.groupValues[3])
            val label = text.removePrefix("Click for").trim().ifEmpty { labelFromFile(file) }
            val mb = sizeMb.find(text)?.groupValues?.get(1)?.toDoubleOrNull()
            MediaSource(
                id = "${e.siteId}-${file.hashCode()}",
                providerId = id,
                providerName = name,
                label = label,
                url = if (href.startsWith("http")) href else "$base/${href.trimStart('/')}",
                kind = SourceKind.TORRENT,
                container = file.substringBeforeLast(".torrent").substringAfterLast('.', "").lowercase().ifEmpty { null },
                sizeBytes = mb?.let { (it * 1024 * 1024).toLong() },
                // The site does not publish resolution or audio details, so nothing is claimed.
                metadataVerified = false,
            )
        }.distinctBy { it.url }.toList()

        val m = Movie(
            id = "$id:${e.siteId}",
            title = e.title,
            genres = e.genres.sorted(),
            overview = description(html, e.title),
            posterUrl = poster.find(html)?.groupValues?.get(1)?.let { if (it.startsWith("http")) it else "$base/${it.trimStart('/')}" },
            sources = torrents,
            addedAtEpochMs = addedRank,
        )
        details[m.id] = m
        return m
    }

    override suspend fun search(query: SearchQuery, limit: Int): List<Movie> {
        val words = query.text.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        val hits = load().values.filter { e ->
            words.all { e.title.lowercase().contains(it) } &&
                (query.genre == null || e.genres.any { it.equals(query.genre, true) })
        }.take(limit)
        // Full details (poster, links) for the first results; the rest load when opened.
        return coroutineScope {
            hits.mapIndexed { i, e ->
                async { if (i < 12) runCatching { detailed(e) }.getOrElse { basicMovie(e) } else basicMovie(e) }
            }.awaitAll()
        }
    }

    override suspend fun recentlyAdded(limit: Int): List<Movie> {
        val cat = load()
        val newest = runCatching { get("$base/new20.html") }.getOrNull()
            ?.let { html -> movieLink.findAll(html).map { it.groupValues[1] }.distinct().toList() }
            .orEmpty()
        val now = System.currentTimeMillis()
        return coroutineScope {
            newest.mapNotNull { cat[it] ?: return@mapNotNull null }.mapIndexed { i, e ->
                async { runCatching { detailed(e, now - i) }.getOrElse { basicMovie(e) } }
            }.awaitAll()
        }.take(limit)
    }

    override suspend fun details(movie: Movie): Movie {
        val siteId = movie.id.substringAfter("$id:", "").ifEmpty { return movie }
        val e = load()[siteId] ?: Entry(siteId, movie.title, movie.genres.toMutableSet())
        return detailed(e, movie.addedAtEpochMs)
    }

    // ---- helpers ----

    private fun clean(s: String) = s.replace(Regex("<[^>]+>"), " ")
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
        .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
        .replace(Regex("\\s+"), " ").trim()

    private fun labelFromFile(file: String): String {
        val f = file.removeSuffix(".torrent")
        val ext = f.substringAfterLast('.', "").uppercase()
        return when {
            f.contains("_PSP", true) -> "PSP $ext"
            f.contains("ipod", true) -> "iPod $ext"
            f.contains("_PDA", true) -> "PDA $ext"
            ext == "AVI" -> "DivX AVI"
            else -> ext.ifEmpty { "Torrent" }
        }
    }

    /** Text between the title and the first download/IMDB marker on the page. */
    private fun description(html: String, title: String): String? {
        val body = clean(html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " "))
        val start = body.lastIndexOf(title).takeIf { it >= 0 } ?: return null
        val rest = body.substring(start + title.length)
        val end = listOf("Click Here for IMDB", "Watch Now", "Click for", "Have us make", "Download Below")
            .map { rest.indexOf(it, ignoreCase = true) }.filter { it >= 0 }.minOrNull() ?: minOf(rest.length, 400)
        return rest.substring(0, end).trim(' ', '-', '–', '|').take(600).ifBlank { null }
    }

    companion object {
        fun matches(url: String) = url.contains("publicdomaintorrents.", ignoreCase = true)
    }
}
