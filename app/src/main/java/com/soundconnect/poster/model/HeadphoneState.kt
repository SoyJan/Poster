package com.soundconnect.poster.model

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color

enum class CodecType {
    LDAC,
    AAC,
    SBC;

    val isHiRes: Boolean
        get() = this == LDAC
}

enum class NcMode {
    ANC,
    AMBIENT,
    OFF
}

enum class HudAction {
    ANC,
    AMBIENT,
    NC_OFF,
    POWER_OFF,
    POWER_ON
}

enum class MediaSource {
    NONE,
    LOCAL_APP,
    MULTIPOINT
}

data class HudEvent(
    val action: HudAction,
    val id: Long = System.nanoTime()
)

data class RemotePlaybackState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val album: String = ""
)

data class NowPlayingState(
    val isActive: Boolean = false,
    val isPlaying: Boolean = false,
    val source: MediaSource = MediaSource.NONE,
    val sourcePackageName: String? = null,
    val sourceAppIcon: Bitmap? = null,
    val sourceIconIsMonochrome: Boolean = true,
    val title: String = "",
    val artist: String = "",
    val albumArt: Bitmap? = null,
    val bgStart: Color = Color(0xFF102A3A),
    val bgMid: Color = Color(0xFF1C3948),
    val bgEnd: Color = Color(0xFF122936),
    val glowColor: Color = Color(0x57A4866C)
)

enum class AudioBrand {
    SONY,
    XIAOMI
}

enum class PosterTheme {
    STUDIO_POSTER,
    CARBON_EMBER
}

enum class SonyHeadphoneModel(
    val defaultDisplayName: String,
    val brand: AudioBrand,
    val theme: PosterTheme,
    val supportsAnc: Boolean,
    val supportsLdac: Boolean,
    val usesSonyMdr: Boolean,
    val defaultCodec: CodecType
) {
    WH_XB910N(
        defaultDisplayName = "WH-XB910N",
        brand = AudioBrand.SONY,
        theme = PosterTheme.STUDIO_POSTER,
        supportsAnc = true,
        supportsLdac = true,
        usesSonyMdr = true,
        defaultCodec = CodecType.LDAC
    ),
    WH_CH720N(
        defaultDisplayName = "WH-CH720N",
        brand = AudioBrand.SONY,
        theme = PosterTheme.STUDIO_POSTER,
        supportsAnc = true,
        supportsLdac = false,
        usesSonyMdr = true,
        defaultCodec = CodecType.AAC
    ),
    WH_CH520(
        defaultDisplayName = "WH-CH520",
        brand = AudioBrand.SONY,
        theme = PosterTheme.STUDIO_POSTER,
        supportsAnc = false,
        supportsLdac = false,
        usesSonyMdr = true,
        defaultCodec = CodecType.AAC
    ),
    WI_C100(
        defaultDisplayName = "WI-C100",
        brand = AudioBrand.SONY,
        theme = PosterTheme.STUDIO_POSTER,
        supportsAnc = false,
        supportsLdac = false,
        usesSonyMdr = true,
        defaultCodec = CodecType.AAC
    ),
    XIAOMI_SOUND_POCKET(
        defaultDisplayName = "Xiaomi Sound Pocket",
        brand = AudioBrand.XIAOMI,
        theme = PosterTheme.CARBON_EMBER,
        supportsAnc = false,
        supportsLdac = false,
        usesSonyMdr = false,
        defaultCodec = CodecType.SBC
    )
}

data class HeadphoneUiState(
    val model: SonyHeadphoneModel = SonyHeadphoneModel.WH_XB910N,
    val deviceName: String = "WH-XB910N",
    val isConnected: Boolean = false,
    val isPoweredOff: Boolean = false,
    val batteryLevel: Int = 84,
    val isCharging: Boolean = false,
    val codec: CodecType = CodecType.LDAC,
    val sampleRateLabel: String = "96 kHz",
    val bitDepthLabel: String = "24-bit",
    val dseeEnabled: Boolean = false,
    val ncMode: NcMode = NcMode.ANC,
    val isTwsStereoMode: Boolean = false,
    val lastHudEvent: HudEvent? = null,
    val remotePlayback: RemotePlaybackState = RemotePlaybackState()
) {
    val codecSpecsText: String
        get() = "$sampleRateLabel · $bitDepthLabel"
}
