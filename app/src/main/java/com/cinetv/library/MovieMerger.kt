package com.cinetv.library

import com.cinetv.model.Movie
import java.text.Normalizer

/**
 * Merges the same film found on several providers into one Movie with all its sources,
 * so the ranking engine can choose between them. Earlier lists win on metadata (provider priority order).
 */
object MovieMerger {

    fun key(m: Movie): String {
        val t = Normalizer.normalize(m.title, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
        return "$t|${m.year ?: "?"}"
    }

    fun merge(lists: List<List<Movie>>): List<Movie> {
        val out = LinkedHashMap<String, Movie>()
        for (list in lists) for (m in list) {
            val k = key(m)
            val existing = out[k]
            out[k] = if (existing == null) m else combine(existing, m)
        }
        return out.values.toList()
    }

    private fun combine(a: Movie, b: Movie) = a.copy(
        originalTitle = a.originalTitle ?: b.originalTitle,
        originalLanguage = if (a.originalLanguage == null || (a.originalLanguageInferred && !b.originalLanguageInferred && b.originalLanguage != null)) b.originalLanguage else a.originalLanguage,
        originalLanguageInferred = if (a.originalLanguage == null) b.originalLanguageInferred else a.originalLanguageInferred && b.originalLanguageInferred,
        genres = (a.genres + b.genres).distinctBy { it.lowercase() },
        durationMinutes = a.durationMinutes ?: b.durationMinutes,
        overview = a.overview ?: b.overview,
        posterUrl = a.posterUrl ?: b.posterUrl,
        backdropUrl = a.backdropUrl ?: b.backdropUrl,
        sources = (a.sources + b.sources).distinctBy { it.providerId + "/" + it.id },
        addedAtEpochMs = maxOf(a.addedAtEpochMs, b.addedAtEpochMs),
    )
}
