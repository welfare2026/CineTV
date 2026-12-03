package com.cinetv.model

import kotlinx.serialization.Serializable

/** Only two library categories exist. Everything else is OTHER and never shown in the 4K/1080p rows. */
@Serializable
enum class ResolutionClass(val label: String) { UHD_2160("4K"), FHD_1080("1080p"), OTHER("Other") }

@Serializable
enum class VideoCodec(val label: String) { HEVC("HEVC"), AVC("H.264"), AV1("AV1"), VP9("VP9"), OTHER("Other") }

@Serializable
enum class HdrFormat(val label: String) {
    SDR("SDR"), HDR10("HDR10"), HDR10_PLUS("HDR10+"), HLG("HLG"), DOLBY_VISION("Dolby Vision")
}

@Serializable
enum class AudioCodec(val label: String) {
    EAC3("Dolby Digital Plus"),
    AC3("Dolby Digital"),
    TRUEHD("Dolby TrueHD"),
    DTS("DTS"),
    DTS_HD("DTS-HD MA"),
    AAC("AAC"),
    OPUS("Opus"),
    FLAC("FLAC"),
    MP3("MP3"),
    OTHER("Other"),
}

@Serializable
data class VideoStream(
    val width: Int,
    val height: Int,
    val codec: VideoCodec,
    val hdr: HdrFormat = HdrFormat.SDR,
    val bitrateKbps: Int? = null,
)

@Serializable
data class AudioStream(
    val index: Int,
    val codec: AudioCodec,
    /** Real channel count reported by the container/decoder. Titles such as "5.1" are never trusted. */
    val channels: Int,
    val language: String? = null,
    val title: String? = null,
    val isAtmos: Boolean = false,
    val isDtsX: Boolean = false,
    val isDefault: Boolean = false,
)

@Serializable
data class SubtitleStream(
    val index: Int,
    val language: String? = null,
    val title: String? = null,
    val isExternal: Boolean = false,
    val url: String? = null,
    val mimeType: String? = null,
)

@Serializable
enum class SourceKind { HTTP, TORRENT }

@Serializable
data class MediaSource(
    val id: String,
    val providerId: String,
    val providerName: String = "",
    val label: String = "",
    val url: String,
    val kind: SourceKind = SourceKind.HTTP,
    val container: String? = null,
    val sizeBytes: Long? = null,
    val video: VideoStream? = null,
    val audio: List<AudioStream> = emptyList(),
    val subtitles: List<SubtitleStream> = emptyList(),
    /** True only when stream properties came from probing the media (e.g. Jellyfin/ffprobe), not from a filename. */
    val metadataVerified: Boolean = false,
    val seeders: Int? = null,
    /** 0..1 – provider-reported or measured stability. */
    val reliability: Float = 1f,
    val integrityVerified: Boolean = false,
)

@Serializable
data class Movie(
    val id: String,
    val title: String,
    val originalTitle: String? = null,
    val year: Int? = null,
    /** ISO 639-1 or 639-2 code. */
    val originalLanguage: String? = null,
    /** True when originalLanguage was inferred (e.g. from the default audio track) rather than supplied by metadata. */
    val originalLanguageInferred: Boolean = false,
    val genres: List<String> = emptyList(),
    val durationMinutes: Int? = null,
    val overview: String? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val sources: List<MediaSource> = emptyList(),
    val addedAtEpochMs: Long = 0,
)

enum class LibraryLanguage(val displayName: String, val iso1: String, val aliases: Set<String>) {
    MALAYALAM("Malayalam", "ml", setOf("mal")),
    TAMIL("Tamil", "ta", setOf("tam")),
    HINDI("Hindi", "hi", setOf("hin")),
    TELUGU("Telugu", "te", setOf("tel")),
    KANNADA("Kannada", "kn", setOf("kan")),
    ENGLISH("English", "en", setOf("eng")),
    ARABIC("Arabic", "ar", setOf("ara")),
    OTHER("Other languages", "", emptySet());

    fun matches(code: String?): Boolean = this != OTHER && fromCode(code) == this

    companion object {
        val named = entries.filter { it != OTHER }

        fun fromCode(code: String?): LibraryLanguage {
            val c = code?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return OTHER
            return named.firstOrNull { c == it.iso1 || c in it.aliases || c == it.displayName.lowercase() } ?: OTHER
        }

        /** Normalises any ISO code so "mal" and "ml" compare equal; unknown codes are returned lower-cased. */
        fun normalize(code: String?): String? {
            val c = code?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "und" } ?: return null
            val lang = fromCode(c)
            return if (lang == OTHER) c else lang.iso1
        }
    }
}

val Movie.libraryLanguage: LibraryLanguage get() = LibraryLanguage.fromCode(originalLanguage)

val Movie.audioLanguages: Set<String>
    get() = sources.flatMap { s -> s.audio.mapNotNull { LibraryLanguage.normalize(it.language) } }.toSet()

val Movie.hasSubtitles: Boolean get() = sources.any { it.subtitles.isNotEmpty() }
