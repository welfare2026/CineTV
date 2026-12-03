package com.cinetv

import com.cinetv.library.AudioFilter
import com.cinetv.library.FilterEngine
import com.cinetv.library.FilterSpec
import com.cinetv.library.MovieMerger
import com.cinetv.media.AudioOutputCapabilities
import com.cinetv.media.AudioTrackDetector
import com.cinetv.media.ResolutionDetector
import com.cinetv.model.*
import com.cinetv.ranking.DeviceProfile
import com.cinetv.ranking.RankingPreferences
import com.cinetv.ranking.SourceRankingEngine
import org.junit.Assert.*
import org.junit.Test

class CoreLogicTest {

    private val tv = DeviceProfile(
        hevcHardware = true, av1Hardware = false, uhdDecode = true,
        hdrSupport = setOf(HdrFormat.HDR10), audio = AudioOutputCapabilities.TYPICAL_TV_WITH_AVR,
    )

    private fun src(
        id: String, w: Int, h: Int, codec: VideoCodec = VideoCodec.HEVC,
        audio: List<AudioStream>, verified: Boolean = true, hdr: HdrFormat = HdrFormat.SDR,
    ) = MediaSource(id = id, providerId = "p", url = "http://x/$id", video = VideoStream(w, h, codec, hdr), audio = audio, metadataVerified = verified)

    private val eac3_51 = AudioStream(0, AudioCodec.EAC3, 6, "mal")
    private val ac3_51 = AudioStream(0, AudioCodec.AC3, 6, "mal")
    private val aac_20 = AudioStream(0, AudioCodec.AAC, 2, "mal")
    private val fakeSurround = AudioStream(0, AudioCodec.AAC, 2, "mal", title = "5.1 Surround")

    @Test fun resolutionClassification() {
        assertEquals(ResolutionClass.UHD_2160, ResolutionDetector.classify(VideoStream(3840, 2160, VideoCodec.HEVC)))
        assertEquals(ResolutionClass.UHD_2160, ResolutionDetector.classify(VideoStream(3840, 1600, VideoCodec.HEVC)))
        assertEquals(ResolutionClass.FHD_1080, ResolutionDetector.classify(VideoStream(1920, 1080, VideoCodec.AVC)))
        assertEquals(ResolutionClass.FHD_1080, ResolutionDetector.classify(VideoStream(1920, 800, VideoCodec.AVC)))
        assertEquals(ResolutionClass.OTHER, ResolutionDetector.classify(VideoStream(2560, 1440, VideoCodec.AVC)))
        assertEquals(ResolutionClass.OTHER, ResolutionDetector.classify(VideoStream(1280, 720, VideoCodec.AVC)))
        // Unverified (filename-only) sources never enter a category
        assertNull(ResolutionDetector.categoryOf(src("a", 3840, 2160, audio = listOf(eac3_51), verified = false)))
    }

    @Test fun stereoTitledAsSurroundIsStereo() {
        assertFalse(AudioTrackDetector.isGenuineSurround(fakeSurround))
        val c = AudioTrackDetector.selectBest(listOf(fakeSurround), AudioOutputCapabilities.TYPICAL_TV_WITH_AVR)!!
        assertFalse(c.surround)
    }

    @Test fun audioPriorityOrder() {
        val tracks = listOf(
            AudioStream(0, AudioCodec.AAC, 6, "en"),
            AudioStream(1, AudioCodec.AC3, 6, "en"),
            AudioStream(2, AudioCodec.EAC3, 6, "en"),
            AudioStream(3, AudioCodec.AAC, 2, "en"),
        )
        assertEquals(2, AudioTrackDetector.selectBest(tracks, AudioOutputCapabilities.TYPICAL_TV_WITH_AVR)!!.stream.index)
    }

    @Test fun stereoOutputPrefersNativeStereoMix() {
        val tracks = listOf(AudioStream(0, AudioCodec.EAC3, 6, "en"), AudioStream(1, AudioCodec.AAC, 2, "en"))
        assertEquals(1, AudioTrackDetector.selectBest(tracks, AudioOutputCapabilities.STEREO_ONLY)!!.stream.index)
    }

    @Test fun preferredLanguageWins() {
        val tracks = listOf(AudioStream(0, AudioCodec.EAC3, 6, "hin"), AudioStream(1, AudioCodec.AAC, 2, "mal"))
        assertEquals(1, AudioTrackDetector.selectBest(tracks, AudioOutputCapabilities.TYPICAL_TV_WITH_AVR, "ml")!!.stream.index)
    }

    @Test fun defaultRankingIs1080pWith51() {
        val ranked = SourceRankingEngine.rank(
            listOf(
                src("uhd", 3840, 2160, audio = listOf(eac3_51)),
                src("fhd-stereo", 1920, 1080, audio = listOf(aac_20)),
                src("fhd-ac3", 1920, 1080, audio = listOf(ac3_51)),
                src("fhd-eac3", 1920, 1080, audio = listOf(eac3_51)),
            ), RankingPreferences(), tv,
        )
        assertEquals(listOf("fhd-eac3", "fhd-ac3", "fhd-stereo", "uhd"), ranked.map { it.source.id })
    }

    @Test fun fallsBackWhen1080pMissing() {
        val ranked = SourceRankingEngine.rank(
            listOf(src("720", 1280, 720, audio = listOf(eac3_51)), src("uhd", 3840, 2160, audio = listOf(eac3_51))),
            RankingPreferences(), tv,
        )
        assertEquals("uhd", ranked.first().source.id)
        // A device without HEVC hardware must not pick the HEVC source
        val noHevc = tv.copy(hevcHardware = false)
        val r2 = SourceRankingEngine.rank(
            listOf(src("hevc", 1920, 1080, VideoCodec.HEVC, listOf(eac3_51)), src("avc", 1920, 1080, VideoCodec.AVC, listOf(aac_20))),
            RankingPreferences(), noHevc,
        )
        assertEquals("avc", r2.first().source.id)
    }

    @Test fun prefers4kWhenUserOptsIn() {
        val ranked = SourceRankingEngine.rank(
            listOf(src("fhd", 1920, 1080, audio = listOf(eac3_51)), src("uhd", 3840, 2160, audio = listOf(eac3_51))),
            RankingPreferences(preferredResolution = ResolutionClass.UHD_2160), tv,
        )
        assertEquals("uhd", ranked.first().source.id)
    }

    @Test fun combinedFiltersNeedOneSource() {
        val movie = Movie(
            id = "m", title = "Test", originalLanguage = "ml",
            sources = listOf(src("uhd-stereo", 3840, 2160, audio = listOf(aac_20)), src("fhd-51", 1920, 1080, audio = listOf(eac3_51))),
        )
        val malayalam4k51 = FilterSpec(setOf(LibraryLanguage.MALAYALAM), resolution = ResolutionClass.UHD_2160, audio = AudioFilter.SURROUND_51)
        val malayalam1080p51 = malayalam4k51.copy(resolution = ResolutionClass.FHD_1080)
        assertFalse(FilterEngine.matches(movie, malayalam4k51, emptySet()))
        assertTrue(FilterEngine.matches(movie, malayalam1080p51, emptySet()))
        assertFalse(FilterEngine.matches(movie, malayalam1080p51.copy(languages = setOf(LibraryLanguage.TAMIL)), emptySet()))
    }

    @Test fun mergeAcrossProviders() {
        val a = Movie("a:1", "Drishyam", year = 2013, sources = listOf(src("x", 1920, 1080, audio = listOf(aac_20))))
        val b = Movie("b:9", "drishyam", year = 2013, posterUrl = "p", sources = listOf(src("y", 3840, 2160, audio = listOf(eac3_51)).copy(providerId = "q")))
        val merged = MovieMerger.merge(listOf(listOf(a), listOf(b)))
        assertEquals(1, merged.size)
        assertEquals(2, merged[0].sources.size)
        assertEquals("p", merged[0].posterUrl)
    }
}
