package com.cinetv.library

import com.cinetv.media.AudioTrackDetector
import com.cinetv.media.ResolutionDetector
import com.cinetv.model.AudioCodec
import com.cinetv.model.HdrFormat
import com.cinetv.model.LibraryLanguage
import com.cinetv.model.MediaSource
import com.cinetv.model.Movie
import com.cinetv.model.ResolutionClass
import com.cinetv.model.libraryLanguage
import kotlinx.serialization.Serializable

@Serializable
enum class AudioFilter(val label: String) { ANY("Any audio"), SURROUND_51("5.1+"), ATMOS("Dolby Atmos"), DTS_X("DTS:X") }

@Serializable
data class FilterSpec(
    val languages: Set<LibraryLanguage> = emptySet(),
    /** Also match movies that have a dubbed audio track in the language. */
    val includeAudioLanguages: Boolean = false,
    val resolution: ResolutionClass? = null,
    val audio: AudioFilter = AudioFilter.ANY,
    val audioCodecs: Set<AudioCodec> = emptySet(),
    val hdr: Set<HdrFormat> = emptySet(),
    val genres: Set<String> = emptySet(),
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
    val favoritesOnly: Boolean = false,
) {
    val isEmpty: Boolean get() = this == FilterSpec()

    fun describe(): String = buildList {
        if (languages.isNotEmpty()) add(languages.joinToString("/") { it.displayName })
        resolution?.let { add(it.label) }
        if (audio != AudioFilter.ANY) add(audio.label)
        if (audioCodecs.isNotEmpty()) add(audioCodecs.joinToString("/") { it.label })
        if (hdr.isNotEmpty()) add(hdr.joinToString("/") { it.label })
        if (genres.isNotEmpty()) add(genres.joinToString("/"))
        if (yearFrom != null || yearTo != null) add("${yearFrom ?: "…"}–${yearTo ?: "…"}")
        if (favoritesOnly) add("Favorites")
    }.joinToString(" + ").ifEmpty { "All movies" }
}

object FilterEngine {

    fun apply(movies: List<Movie>, spec: FilterSpec, favorites: Set<String>): List<Movie> =
        movies.filter { matches(it, spec, favorites) }

    fun matches(movie: Movie, spec: FilterSpec, favorites: Set<String>): Boolean {
        if (spec.favoritesOnly && movie.id !in favorites) return false
        if (spec.languages.isNotEmpty() && !languageMatches(movie, spec)) return false
        if (spec.genres.isNotEmpty() && movie.genres.none { g -> spec.genres.any { it.equals(g, true) } }) return false
        spec.yearFrom?.let { from -> if ((movie.year ?: return false) < from) return false }
        spec.yearTo?.let { to -> if ((movie.year ?: return false) > to) return false }

        val needsTech = spec.resolution != null || spec.audio != AudioFilter.ANY ||
            spec.audioCodecs.isNotEmpty() || spec.hdr.isNotEmpty()
        // Technical filters must be satisfied by ONE source: "Malayalam + 4K + 5.1" means a 4K file that has 5.1.
        return !needsTech || movie.sources.any { sourceMatches(it, spec) }
    }

    private fun languageMatches(movie: Movie, spec: FilterSpec): Boolean {
        val original = movie.libraryLanguage
        if (original in spec.languages) return true
        if (!spec.includeAudioLanguages) return false
        return movie.sources.any { s -> s.audio.any { a -> LibraryLanguage.fromCode(a.language).let { it != LibraryLanguage.OTHER && it in spec.languages } } }
    }

    fun sourceMatches(src: MediaSource, spec: FilterSpec): Boolean {
        spec.resolution?.let { if (ResolutionDetector.categoryOf(src) != it) return false }
        if (spec.hdr.isNotEmpty() && src.video?.hdr !in spec.hdr) return false
        val audioOk = src.audio.any { a ->
            val kindOk = when (spec.audio) {
                AudioFilter.ANY -> true
                AudioFilter.SURROUND_51 -> AudioTrackDetector.isGenuineSurround(a)
                AudioFilter.ATMOS -> a.isAtmos
                AudioFilter.DTS_X -> a.isDtsX
            }
            kindOk && (spec.audioCodecs.isEmpty() || a.codec in spec.audioCodecs)
        }
        return audioOk || (spec.audio == AudioFilter.ANY && spec.audioCodecs.isEmpty())
    }

    // ---- Category helpers used by the home rows ----

    fun inResolution(movie: Movie, res: ResolutionClass) = movie.sources.any { ResolutionDetector.categoryOf(it) == res }
    fun hasAtmos(movie: Movie) = movie.sources.any { s -> s.audio.any { it.isAtmos } }
    fun hasSurround(movie: Movie) = movie.sources.any { s -> s.audio.any(AudioTrackDetector::isGenuineSurround) }

    /** Best verified badge for a poster: 4K beats 1080p; null if neither is verified. */
    fun posterBadge(movie: Movie): ResolutionClass? {
        val cats = movie.sources.mapNotNull { ResolutionDetector.categoryOf(it) }
        return when {
            ResolutionClass.UHD_2160 in cats -> ResolutionClass.UHD_2160
            ResolutionClass.FHD_1080 in cats -> ResolutionClass.FHD_1080
            else -> null
        }
    }
}
