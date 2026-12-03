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
    XIAOMI,
    APPLE
}

enum class PosterTheme {
    STUDIO_POSTER,
    CARBON_EMBER,
    CUPERTINO_GLASS
}

enum class AirPodPlacement {
    IN_EAR,
    OUT_OF_EAR,
    IN_CASE,
    UNKNOWN
}

enum class AirPodsArtVariant {
    BOTH_IN_EAR,
    LEFT_ONLY,
    RIGHT_ONLY,
    ON_CASE
}

data class AirPodsTelemetry(
    val hasLiveBle: Boolean = false,
    val leftBattery: Int? = null,
    val rightBattery: Int? = null,
    val caseBattery: Int? = null,
    val leftCharging: Boolean = false,
    val rightCharging: Boolean = false,
    val caseCharging: Boolean = false,
    val leftPlacement: AirPodPlacement = AirPodPlacement.UNKNOWN,
    val rightPlacement: AirPodPlacement = AirPodPlacement.UNKNOWN,
    val isLidOpen: Boolean = false,
    val autoPauseEnabled: Boolean = true,
    val pingingSide: String? = null,
    val rssi: Int = 0,
    val modelHex: String = "1320",
    val lastPacketAtMs: Long = 0L
) {
    val inEarCount: Int
        get() = (if (leftPlacement == AirPodPlacement.IN_EAR) 1 else 0) +
            (if (rightPlacement == AirPodPlacement.IN_EAR) 1 else 0)

    val artVariant: AirPodsArtVariant
        get() = when {
            !hasLiveBle -> AirPodsArtVariant.ON_CASE
            leftPlacement == AirPodPlacement.IN_EAR && rightPlacement == AirPodPlacement.IN_EAR ->
                AirPodsArtVariant.BOTH_IN_EAR
            leftPlacement == AirPodPlacement.IN_EAR ->
                AirPodsArtVariant.LEFT_ONLY
            rightPlacement == AirPodPlacement.IN_EAR ->
                AirPodsArtVariant.RIGHT_ONLY
            else -> AirPodsArtVariant.ON_CASE
        }

    val wearSummary: String
        get() = when {
            !hasLiveBle -> "BLE en espera"
            inEarCount == 2 -> "En ambos oídos"
            leftPlacement == AirPodPlacement.IN_EAR -> "Solo oído izq."
            rightPlacement == AirPodPlacement.IN_EAR -> "Solo oído der."
            isLidOpen -> "Estuche abierto"
            leftPlacement == AirPodPlacement.IN_CASE && rightPlacement == AirPodPlacement.IN_CASE -> "En el estuche"
            else -> "Fuera de los oídos"
        }

    val compactBatterySummary: String
        get() {
            val l = leftBattery?.let { "L $it%${if (leftCharging) "⚡" else ""}" } ?: "L --"
            val c = caseBattery?.let { "C $it%${if (caseCharging) "⚡" else ""}" }
            val r = rightBattery?.let { "R $it%${if (rightCharging) "⚡" else ""}" } ?: "R --"
            return if (c != null) "$l · $c · $r" else "$l · $r"
        }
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
    ),
    AIRPODS_3(
        defaultDisplayName = "AirPods (3.ª gen.)",
        brand = AudioBrand.APPLE,
        theme = PosterTheme.CUPERTINO_GLASS,
        supportsAnc = false,
        supportsLdac = false,
        usesSonyMdr = false,
        defaultCodec = CodecType.AAC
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
    val airPods: AirPodsTelemetry = AirPodsTelemetry(),
    val lastHudEvent: HudEvent? = null,
    val remotePlayback: RemotePlaybackState = RemotePlaybackState()
) {
    val codecSpecsText: String
        get() = "$sampleRateLabel · $bitDepthLabel"
}
