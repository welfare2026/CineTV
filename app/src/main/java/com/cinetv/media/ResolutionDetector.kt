package com.cinetv.media

import com.cinetv.model.MediaSource
import com.cinetv.model.ResolutionClass
import com.cinetv.model.VideoStream
import kotlin.math.max
import kotlin.math.min

object ResolutionDetector {

    /**
     * Classifies real decoded dimensions. Uses both axes so cropped "scope" films still land correctly
     * (3840x1600 is 4K, 1920x800 is 1080p). 1440p, 720p and SD are OTHER and never join the two categories.
     */
    fun classify(video: VideoStream?): ResolutionClass? {
        if (video == null || video.width <= 0 || video.height <= 0) return null
        val w = max(video.width, video.height)
        val h = min(video.width, video.height)
        return when {
            w >= 3200 || h >= 2000 -> ResolutionClass.UHD_2160
            w <= 2200 && (w >= 1800 || h >= 1000) -> ResolutionClass.FHD_1080
            else -> ResolutionClass.OTHER
        }
    }

    /** Library category: only verified media properties qualify, so filenames can never place a movie in 4K/1080p. */
    fun categoryOf(source: MediaSource): ResolutionClass? =
        if (source.metadataVerified) classify(source.video) else null

    private val uhdName = Regex("""(?i)\b(2160p|4k|uhd)\b""")
    private val fhdName = Regex("""(?i)\b1080p\b""")

    /** Display-only hint for unverified sources (shown with a "?" marker), never used for categorisation. */
    fun filenameHint(name: String): ResolutionClass? = when {
        uhdName.containsMatchIn(name) -> ResolutionClass.UHD_2160
        fhdName.containsMatchIn(name) -> ResolutionClass.FHD_1080
        else -> null
    }
}
