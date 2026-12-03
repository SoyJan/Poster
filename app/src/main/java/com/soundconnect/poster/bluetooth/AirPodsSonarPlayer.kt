package com.soundconnect.poster.bluetooth

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

/**
 * Generates a crisp, pleasant Cupertino-style rising chime panned strictly 100% Left or 100% Right
 * over the active stereo A2DP Bluetooth channel to help locate a single AirPod without root.
 */
class AirPodsSonarPlayer(
    private val scope: CoroutineScope,
    private val onActiveSideChanged: (String?) -> Unit
) {
    companion object {
        private const val SAMPLE_RATE = 44100
    }

    @Volatile
    private var activeSide: String? = null
    private var playJob: Job? = null

    fun ping(side: String) {
        // Tapping the same side while playing cancels immediately
        if (activeSide == side && playJob?.isActive == true) {
            stop()
            return
        }
        stop()

        activeSide = side
        onActiveSideChanged(side)

        playJob = scope.launch(Dispatchers.Default) {
            val pcm = buildChirpPcm(leftOnly = side == "L")
            var track: AudioTrack? = null
            try {
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(pcm.size * 2)

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                track.play()
                // Play 3 crisp rising pulses (~1.6 seconds total)
                repeat(3) {
                    if (!isActive) return@repeat
                    track.write(pcm, 0, pcm.size)
                }
                if (isActive) {
                    track.stop()
                }
            } catch (_: Exception) {
            } finally {
                try {
                    track?.release()
                } catch (_: Exception) {
                }
                if (activeSide == side) {
                    activeSide = null
                    onActiveSideChanged(null)
                }
            }
        }
    }

    fun stop() {
        playJob?.cancel()
        playJob = null
        if (activeSide != null) {
            activeSide = null
            onActiveSideChanged(null)
        }
    }

    /**
     * Synthesizes a 520 ms stereo PCM chirp (1760 Hz -> 2200 Hz + brief silence tail)
     * isolated 100% to either the Left or Right channel.
     */
    private fun buildChirpPcm(leftOnly: Boolean): ShortArray {
        val toneSamples = (SAMPLE_RATE * 0.34).toInt()
        val gapSamples = (SAMPLE_RATE * 0.18).toInt()
        val totalFrames = toneSamples + gapSamples
        val pcm = ShortArray(totalFrames * 2)
        val amplitude = 16500.0

        var phase = 0.0
        for (i in 0 until toneSamples) {
            val progress = i.toDouble() / toneSamples
            val freq = if (progress < 0.44) 1760.0 else 2200.0
            phase += 2.0 * PI * freq / SAMPLE_RATE

            // Smooth fade-in/fade-out envelope to prevent clicks
            val env = when {
                progress < 0.08 -> progress / 0.08
                progress > 0.80 -> (1.0 - progress) / 0.20
                else -> 1.0
            }.coerceIn(0.0, 1.0)

            val sample = (sin(phase) * amplitude * env).toInt().toShort()
            val idx = i * 2
            if (leftOnly) {
                pcm[idx] = sample
                pcm[idx + 1] = 0
            } else {
                pcm[idx] = 0
                pcm[idx + 1] = sample
            }
        }
        return pcm
    }
}
