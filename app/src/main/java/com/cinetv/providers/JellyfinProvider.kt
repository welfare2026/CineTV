package com.cinetv.providers

import com.cinetv.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant

/**
 * Adapter for a Jellyfin media server the user owns or has access to.
 * Jellyfin probes every file with ffprobe, so resolution, codecs and channel counts are real media properties.
 */
class JellyfinProvider(
    override val id: String,
    override val name: String,
    override val priority: Int,
    private val baseUrl: String,
    private val apiKey: String,
    private val http: OkHttpClient,
    private val json: Json,
) : ContentProvider {

    private val fields = "MediaSources,Overview,Genres,OriginalTitle,DateCreated,ProductionYear,RunTimeTicks"

    private fun itemsUrl(build: HttpUrl.Builder.() -> Unit): HttpUrl =
        "$baseUrl/Items".toHttpUrl().newBuilder()
            .addQueryParameter("IncludeItemTypes", "Movie")
            .addQueryParameter("Recursive", "true")
            .addQueryParameter("Fields", fields)
            .addQueryParameter("api_key", apiKey)
            .apply(build)
            .build()

    override suspend fun search(query: SearchQuery, limit: Int): List<Movie> = fetch(itemsUrl {
        if (query.text.isNotBlank()) addQueryParameter("SearchTerm", query.text)
        query.year?.let { addQueryParameter("Years", it.toString()) }
        query.genre?.let { addQueryParameter("Genres", it) }
        addQueryParameter("Limit", limit.toString())
    }).let { list ->
        // Jellyfin has no "original language" query; filter on our side.
        if (query.language == null) list else list.filter { it.libraryLanguage == query.language }
    }

    override suspend fun recentlyAdded(limit: Int): List<Movie> = fetch(itemsUrl {
        addQueryParameter("SortBy", "DateCreated")
        addQueryParameter("SortOrder", "Descending")
        addQueryParameter("Limit", limit.toString())
    })

    private suspend fun fetch(url: HttpUrl): List<Movie> = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
            if (r.code == 401) throw IOException("API key rejected")
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val root = json.parseToJsonElement(r.body!!.string()).jsonObject
            root["Items"]?.jsonArray.orEmpty().mapNotNull { runCatching { parseItem(it.jsonObject) }.getOrNull() }
        }
    }

    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.int(k: String) = this[k]?.jsonPrimitive?.intOrNull
    private fun JsonObject.long(k: String) = this[k]?.jsonPrimitive?.longOrNull
    private fun JsonObject.bool(k: String) = this[k]?.jsonPrimitive?.booleanOrNull ?: false

    private fun parseItem(o: JsonObject): Movie {
        val itemId = o.str("Id")!!
        val sources = o["MediaSources"]?.jsonArray.orEmpty().map { parseSource(itemId, it.jsonObject) }
        val defaultAudioLang = sources.firstOrNull()?.audio?.let { a -> (a.firstOrNull { it.isDefault } ?: a.firstOrNull())?.language }
        return Movie(
            id = "$id:$itemId",
            title = o.str("Name") ?: "Untitled",
            originalTitle = o.str("OriginalTitle"),
            year = o.int("ProductionYear"),
            originalLanguage = LibraryLanguage.normalize(defaultAudioLang),
            originalLanguageInferred = true,
            genres = o["Genres"]?.jsonArray.orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull },
            durationMinutes = o.long("RunTimeTicks")?.let { (it / 600_000_000L).toInt() },
            overview = o.str("Overview"),
            posterUrl = "$baseUrl/Items/$itemId/Images/Primary?maxHeight=450&quality=90&api_key=$apiKey",
            backdropUrl = "$baseUrl/Items/$itemId/Images/Backdrop?maxWidth=1280&quality=80&api_key=$apiKey",
            sources = sources,
            addedAtEpochMs = o.str("DateCreated")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0,
        )
    }

    private fun parseSource(itemId: String, ms: JsonObject): MediaSource {
        val msId = ms.str("Id")!!
        val streams = ms["MediaStreams"]?.jsonArray.orEmpty().map { it.jsonObject }
        val v = streams.firstOrNull { it.str("Type") == "Video" }
        val video = v?.let {
            VideoStream(
                width = it.int("Width") ?: 0,
                height = it.int("Height") ?: 0,
                codec = when (it.str("Codec")?.lowercase()) {
                    "hevc", "h265" -> VideoCodec.HEVC
                    "h264", "avc" -> VideoCodec.AVC
                    "av1" -> VideoCodec.AV1
                    "vp9" -> VideoCodec.VP9
                    else -> VideoCodec.OTHER
                },
                hdr = when (it.str("VideoRangeType")?.uppercase()) {
                    "HDR10" -> HdrFormat.HDR10
                    "HDR10PLUS" -> HdrFormat.HDR10_PLUS
                    "HLG" -> HdrFormat.HLG
                    "DOVI", "DOVIWITHHDR10", "DOVIWITHHLG", "DOVIWITHSDR" -> HdrFormat.DOLBY_VISION
                    else -> HdrFormat.SDR
                },
                bitrateKbps = it.int("BitRate")?.div(1000),
            )
        }
        val audio = streams.filter { it.str("Type") == "Audio" }.map { a ->
            val profile = (a.str("Profile").orEmpty() + " " + a.str("DisplayTitle").orEmpty())
            AudioStream(
                index = a.int("Index") ?: 0,
                codec = when (a.str("Codec")?.lowercase()) {
                    "eac3" -> AudioCodec.EAC3
                    "ac3" -> AudioCodec.AC3
                    "truehd" -> AudioCodec.TRUEHD
                    "dts" -> if (a.str("Profile").orEmpty().contains("DTS-HD", true)) AudioCodec.DTS_HD else AudioCodec.DTS
                    "aac" -> AudioCodec.AAC
                    "opus" -> AudioCodec.OPUS
                    "flac" -> AudioCodec.FLAC
                    "mp3" -> AudioCodec.MP3
                    else -> AudioCodec.OTHER
                },
                channels = a.int("Channels") ?: 0,
                language = a.str("Language"),
                title = a.str("DisplayTitle"),
                isAtmos = profile.contains("Atmos", true),
                isDtsX = profile.contains("DTS:X", true),
                isDefault = a.bool("IsDefault"),
            )
        }
        val subs = streams.filter { it.str("Type") == "Subtitle" }.map { s ->
            val index = s.int("Index") ?: 0
            val external = s.bool("IsExternal")
            SubtitleStream(
                index = index,
                language = s.str("Language"),
                title = s.str("DisplayTitle"),
                isExternal = external,
                url = if (external) "$baseUrl/Videos/$itemId/$msId/Subtitles/$index/Stream.srt?api_key=$apiKey" else null,
                mimeType = if (external) "application/x-subrip" else null,
            )
        }
        return MediaSource(
            id = msId,
            providerId = id,
            providerName = name,
            label = ms.str("Name").orEmpty(),
            url = "$baseUrl/Videos/$itemId/stream?static=true&MediaSourceId=$msId&api_key=$apiKey",
            container = ms.str("Container"),
            sizeBytes = ms.long("Size"),
            video = video,
            audio = audio,
            subtitles = subs,
            metadataVerified = video != null && video.width > 0,
            reliability = 1f,
        )
    }
}
