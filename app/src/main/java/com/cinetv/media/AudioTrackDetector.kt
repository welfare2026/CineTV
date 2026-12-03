package com.cinetv.media

import com.cinetv.model.AudioCodec
import com.cinetv.model.AudioStream
import com.cinetv.model.LibraryLanguage

/** What the TV + HDMI chain can actually do. Built on-device by DeviceCapabilities. */
data class AudioOutputCapabilities(
    /** Max PCM channels the current output (HDMI/speakers) accepts. */
    val maxChannels: Int,
    /** Bitstream formats the sink accepts for HDMI passthrough. */
    val passthrough: Set<AudioCodec>,
    /** Formats a decoder on the device can turn into PCM. */
    val decodable: Set<AudioCodec>,
) {
    fun canPlay(codec: AudioCodec) = codec in passthrough || codec in decodable

    /** Can a multichannel stream in this codec reach the speakers as multichannel? */
    fun canOutputSurround(codec: AudioCodec) = codec in passthrough || (codec in decodable && maxChannels >= 6)

    companion object {
        val TYPICAL_TV_WITH_AVR = AudioOutputCapabilities(
            maxChannels = 8,
            passthrough = setOf(AudioCodec.EAC3, AudioCodec.AC3),
            decodable = setOf(AudioCodec.AAC, AudioCodec.AC3, AudioCodec.EAC3, AudioCodec.OPUS, AudioCodec.FLAC, AudioCodec.MP3),
        )
        val STEREO_ONLY = AudioOutputCapabilities(
            maxChannels = 2,
            passthrough = emptySet(),
            decodable = setOf(AudioCodec.AAC, AudioCodec.AC3, AudioCodec.EAC3, AudioCodec.OPUS, AudioCodec.FLAC, AudioCodec.MP3),
        )
    }
}

object AudioTrackDetector {

    data class Choice(val stream: AudioStream, val surround: Boolean, val score: Int, val reason: String)

    fun channelLayout(channels: Int): String = when (channels) {
        in Int.MIN_VALUE..0 -> "Unknown"
        1 -> "Mono"
        2 -> "Stereo"
        3 -> "2.1"
        6 -> "5.1"
        7 -> "6.1"
        8 -> "7.1"
        else -> "$channels ch"
    }

    /** Channel count is the only evidence accepted. A stereo track titled "5.1" stays stereo. */
    fun isGenuineSurround(stream: AudioStream): Boolean = stream.channels >= 6

    fun describe(stream: AudioStream): String {
        val extra = when {
            stream.isAtmos -> " Atmos"
            stream.isDtsX -> " DTS:X"
            else -> ""
        }
        return "${stream.codec.label}$extra ${channelLayout(stream.channels)}"
    }

    /** Priority from the spec: E-AC-3 5.1 > AC-3 5.1 > DTS 5.1 > AAC 5.1 > stereo. */
    private fun surroundCodecScore(codec: AudioCodec): Int = when (codec) {
        AudioCodec.EAC3 -> 500
        AudioCodec.AC3 -> 400
        AudioCodec.DTS, AudioCodec.DTS_HD -> 300
        AudioCodec.TRUEHD -> 260
        AudioCodec.AAC -> 200
        else -> 150
    }

    fun score(stream: AudioStream, caps: AudioOutputCapabilities, preferSurround: Boolean = true): Int {
        if (!caps.canPlay(stream.codec)) return -1
        val surroundUsable = preferSurround && isGenuineSurround(stream) && caps.canOutputSurround(stream.codec)
        return when {
            surroundUsable -> {
                val immersive = if ((stream.isAtmos || stream.isDtsX) && stream.codec in caps.passthrough) 20 else 0
                surroundCodecScore(stream.codec) + immersive
            }
            // Multichannel track that would only be down-mixed: a native stereo mix is preferred over it.
            isGenuineSurround(stream) -> 40
            stream.channels == 2 -> 60
            else -> 30
        }
    }

    /**
     * Picks the best compatible track, honouring the preferred language first, then the codec/channel priority.
     * Returns null only when there are no tracks at all.
     */
    fun selectBest(
        streams: List<AudioStream>,
        caps: AudioOutputCapabilities,
        preferredLanguage: String? = null,
        preferSurround: Boolean = true,
    ): Choice? {
        if (streams.isEmpty()) return null
        val wanted = LibraryLanguage.normalize(preferredLanguage)
        val inLanguage = wanted?.let { w -> streams.filter { LibraryLanguage.normalize(it.language) == w } }.orEmpty()
        val pool = inLanguage.ifEmpty { streams }

        val best = pool.maxWithOrNull(
            compareBy<AudioStream> { score(it, caps, preferSurround) }
                .thenBy { it.isDefault }
                .thenByDescending { it.index } // lower index wins a tie
        )!!
        val s = score(best, caps, preferSurround)
        val surround = s >= 150
        val reason = buildString {
            append(describe(best))
            when {
                s < 0 -> append(" (no compatible decoder – trying anyway)")
                surround && best.codec in caps.passthrough -> append(" via HDMI passthrough")
                isGenuineSurround(best) && !surround -> append(" (down-mixed: output is stereo)")
                !surround && pool.any { isGenuineSurround(it) } -> append(" (surround not supported by this output)")
                !surround -> append(" (no 5.1 track available)")
            }
            if (wanted != null && inLanguage.isEmpty()) append(" · preferred language not available")
        }
        return Choice(best, surround, s, reason)
    }
}
