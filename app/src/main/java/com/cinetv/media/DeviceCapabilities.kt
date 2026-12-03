package com.cinetv.media

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import com.cinetv.model.AudioCodec
import com.cinetv.model.HdrFormat
import com.cinetv.ranking.DeviceProfile

/** Reads real decoder, display and HDMI audio capabilities from the device. */
@OptIn(UnstableApi::class)
object DeviceCapabilities {

    fun profile(context: Context): DeviceProfile {
        val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }

        fun hwVideo(mime: String) = decoders.filter { c -> c.supportedTypes.any { it.equals(mime, true) } && isHardware(c) }
        val hevc = hwVideo("video/hevc")
        val avc = hwVideo("video/avc")
        val uhd = (hevc + avc).any { c ->
            c.supportedTypes.filter { it.startsWith("video/") }.any { t ->
                runCatching { c.getCapabilitiesForType(t).videoCapabilities.isSizeSupported(3840, 2160) }.getOrDefault(false)
            }
        }

        return DeviceProfile(
            hevcHardware = hevc.isNotEmpty(),
            av1Hardware = hwVideo("video/av01").isNotEmpty(),
            uhdDecode = uhd,
            hdrSupport = hdrTypes(context),
            audio = audio(context, decoders),
        )
    }

    private fun isHardware(c: MediaCodecInfo): Boolean =
        if (Build.VERSION.SDK_INT >= 29) c.isHardwareAccelerated
        else !c.name.startsWith("OMX.google.", true) && !c.name.startsWith("c2.android.", true)

    @Suppress("DEPRECATION")
    private fun hdrTypes(context: Context): Set<HdrFormat> {
        val dm = context.getSystemService(DisplayManager::class.java) ?: return emptySet()
        val types: IntArray = dm.getDisplay(Display.DEFAULT_DISPLAY)?.hdrCapabilities?.supportedHdrTypes ?: return emptySet()
        val result = mutableSetOf<HdrFormat>()
        for (t in types) {
            when (t) {
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> result += HdrFormat.DOLBY_VISION
                Display.HdrCapabilities.HDR_TYPE_HDR10 -> result += HdrFormat.HDR10
                Display.HdrCapabilities.HDR_TYPE_HLG -> result += HdrFormat.HLG
                4 /* HDR_TYPE_HDR10_PLUS, API 29 */ -> result += HdrFormat.HDR10_PLUS
            }
        }
        return result
    }

    private fun audio(context: Context, decoders: List<MediaCodecInfo>): AudioOutputCapabilities {
        val caps = AudioCapabilities.getCapabilities(context, AudioAttributes.DEFAULT, null)
        val passthrough = buildSet {
            if (caps.supportsEncoding(C.ENCODING_E_AC3) || caps.supportsEncoding(C.ENCODING_E_AC3_JOC)) add(AudioCodec.EAC3)
            if (caps.supportsEncoding(C.ENCODING_AC3)) add(AudioCodec.AC3)
            if (caps.supportsEncoding(C.ENCODING_DTS)) add(AudioCodec.DTS)
            if (caps.supportsEncoding(C.ENCODING_DTS_HD)) add(AudioCodec.DTS_HD)
            if (caps.supportsEncoding(C.ENCODING_DOLBY_TRUEHD)) add(AudioCodec.TRUEHD)
        }
        val mimeToCodec = mapOf(
            "audio/eac3" to AudioCodec.EAC3, "audio/ac3" to AudioCodec.AC3, "audio/vnd.dts" to AudioCodec.DTS,
            "audio/vnd.dts.hd" to AudioCodec.DTS_HD, "audio/true-hd" to AudioCodec.TRUEHD,
            "audio/mp4a-latm" to AudioCodec.AAC, "audio/opus" to AudioCodec.OPUS,
            "audio/flac" to AudioCodec.FLAC, "audio/mpeg" to AudioCodec.MP3,
        )
        val decodable = decoders.flatMap { it.supportedTypes.toList() }.mapNotNull { mimeToCodec[it.lowercase()] }.toSet()
        return AudioOutputCapabilities(caps.maxChannelCount, passthrough, decodable)
    }

    /** Current network estimate from Media3's shared bandwidth meter, in kbit/s (null until measured). */
    fun bandwidthKbps(context: Context): Long? =
        DefaultBandwidthMeter.getSingletonInstance(context).bitrateEstimate
            .takeIf { it > 0 && it != DefaultBandwidthMeter.DEFAULT_INITIAL_BITRATE_ESTIMATE }
            ?.div(1000)
}
