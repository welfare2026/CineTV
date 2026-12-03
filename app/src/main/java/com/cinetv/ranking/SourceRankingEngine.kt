package com.cinetv.ranking

import com.cinetv.media.AudioOutputCapabilities
import com.cinetv.media.AudioTrackDetector
import com.cinetv.media.ResolutionDetector
import com.cinetv.model.HdrFormat
import com.cinetv.model.MediaSource
import com.cinetv.model.ResolutionClass
import com.cinetv.model.SourceKind
import com.cinetv.model.VideoCodec

data class DeviceProfile(
    val hevcHardware: Boolean,
    val av1Hardware: Boolean,
    val uhdDecode: Boolean,
    val hdrSupport: Set<HdrFormat>,
    val audio: AudioOutputCapabilities,
)

data class RankingPreferences(
    val preferredResolution: ResolutionClass = ResolutionClass.FHD_1080,
    val preferSurround: Boolean = true,
    val preferredAudioLanguage: String? = null,
)

data class RankedSource(
    val source: MediaSource,
    val compatible: Boolean,
    val resolution: ResolutionClass?,
    val audioChoice: AudioTrackDetector.Choice?,
    val reasons: List<String>,
) {
    val summary: String get() = reasons.joinToString(" · ")
}

/**
 * Ranks sources lexicographically in the order the spec demands:
 * compatibility → resolution preference → genuine 5.1 → audio codec → stability → speed → integrity → video codec.
 */
object SourceRankingEngine {

    private const val BITRATE_HEADROOM = 1.3

    fun rank(
        sources: List<MediaSource>,
        prefs: RankingPreferences,
        device: DeviceProfile,
        bandwidthKbps: Long? = null,
    ): List<RankedSource> = sources
        .map { evaluate(it, prefs, device, bandwidthKbps) }
        .sortedWith(compareByDescending<Pair<RankedSource, IntArray>> { it.second[0] }
            .thenByDescending { it.second[1] }
            .thenByDescending { it.second[2] }
            .thenByDescending { it.second[3] }
            .thenByDescending { it.second[4] }
            .thenByDescending { it.second[5] }
            .thenByDescending { it.second[6] }
            .thenByDescending { it.second[7] }
            .thenByDescending { it.first.source.sizeBytes ?: 0L }) // last resort: bigger file, usually better quality
        .map { it.first }

    fun best(
        sources: List<MediaSource>,
        prefs: RankingPreferences,
        device: DeviceProfile,
        bandwidthKbps: Long? = null,
    ): RankedSource? = rank(sources, prefs, device, bandwidthKbps).firstOrNull()

    private fun evaluate(
        src: MediaSource,
        prefs: RankingPreferences,
        device: DeviceProfile,
        bandwidthKbps: Long?,
    ): Pair<RankedSource, IntArray> {
        val reasons = mutableListOf<String>()
        val res = ResolutionDetector.categoryOf(src) ?: ResolutionDetector.classify(src.video)
        val video = src.video

        // 0. Compatibility
        val codecOk = when (video?.codec) {
            VideoCodec.HEVC -> device.hevcHardware
            VideoCodec.AV1 -> device.av1Hardware
            else -> true
        }
        val sizeOk = res != ResolutionClass.UHD_2160 || device.uhdDecode
        val compatible = codecOk && sizeOk
        if (!codecOk) reasons += "${video?.codec?.label} not hardware-decodable here"
        if (!sizeOk) reasons += "device cannot decode 4K"

        // 1. Resolution preference. 4K is never chosen automatically while a 1080p source exists.
        val bandwidthOk = bandwidthKbps == null || video?.bitrateKbps == null ||
            video.bitrateKbps * BITRATE_HEADROOM <= bandwidthKbps
        val resTier = when {
            !compatible -> 0
            res == prefs.preferredResolution -> 4
            res == ResolutionClass.FHD_1080 -> 3
            res == ResolutionClass.UHD_2160 -> if (bandwidthOk) 2 else 1
            res == ResolutionClass.OTHER -> 1
            else -> 1 // unknown
        }
        val noDetails = video == null && src.audio.isEmpty()
        when {
            noDetails -> reasons += "quality details not published by this source"
            res == null -> reasons += "resolution unknown"
            res == prefs.preferredResolution -> reasons += "${res.label} (preferred)"
            else -> reasons += res.label + if (res == ResolutionClass.OTHER) " (${video?.height}p)" else ""
        }
        if (!src.metadataVerified && !noDetails) reasons += "unverified metadata"

        // 2 + 3. Audio
        val choice = AudioTrackDetector.selectBest(src.audio, device.audio, prefs.preferredAudioLanguage, prefs.preferSurround)
        val surroundTier = if (choice?.surround == true) 1 else 0
        val audioScore = choice?.score ?: -1
        if (!noDetails) reasons += choice?.reason ?: "no audio information"

        // 4. Stability
        val stability = when (src.kind) {
            SourceKind.TORRENT -> (src.seeders ?: 0).coerceAtMost(50)
            SourceKind.HTTP -> (src.reliability.coerceIn(0f, 1f) * 50).toInt()
        }
        if (src.kind == SourceKind.TORRENT) src.seeders?.let { reasons += "$it seeders" }
        if (src.kind == SourceKind.HTTP && src.reliability < 0.6f) reasons += "unstable source"

        // 5. Speed
        val speedTier = if (bandwidthOk) 1 else 0
        if (!bandwidthOk) reasons += "bitrate may exceed connection speed"

        // 6. Integrity
        val integrity = if (src.integrityVerified || src.metadataVerified) 1 else 0

        // 7. Video codec preference: HEVC when hardware supports it, else H.264
        val vcodec = when (video?.codec) {
            VideoCodec.HEVC -> if (device.hevcHardware) 2 else 0
            VideoCodec.AVC -> 1
            else -> 0
        }
        if (video != null && compatible) reasons += video.codec.label +
            if (video.hdr != HdrFormat.SDR) " ${video.hdr.label}" else ""

        val ranked = RankedSource(src, compatible, res, choice, reasons)
        return ranked to intArrayOf(
            if (compatible) 1 else 0, resTier, surroundTier, audioScore, stability, speedTier, integrity, vcodec,
        )
    }
}
