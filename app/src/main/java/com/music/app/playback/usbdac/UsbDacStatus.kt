/*
 * Copyright (c) 2026 Music App Contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.music.app.playback.usbdac

import android.annotation.SuppressLint
import android.media.AudioFormat
import androidx.compose.runtime.Immutable
import com.music.app.core.model.audiodevice.BitPerfectState
import java.util.Locale

/**
 * Live state of the opt-in Direct USB DAC (`dev.usbdac`) output pipeline.
 */
@Immutable
sealed class UsbDacStatus {
    data object Disabled : UsbDacStatus()
    data object NoDevice : UsbDacStatus()
    data class PermissionRequired(val deviceName: String) : UsbDacStatus()
    data class Ready(val deviceName: String) : UsbDacStatus()

    data class Active(
        val deviceName: String,
        val sampleRate: Int,
        val channelCount: Int,
        val validBits: Int,
        val subslotBytes: Int,
        val isBitPerfectVerified: Boolean,
        val hasHardwareVolume: Boolean,
        val volumeLevel: Float,
        val volumeDb: Double? = null
    ) : UsbDacStatus() {

        val sampleRateLabel: String
            get() = formatSampleRate(sampleRate)

        val volumeLabel: String
            get() {
                val pct = (volumeLevel.coerceIn(0f, 1f) * 100f).toInt()
                return if (hasHardwareVolume && volumeDb != null) {
                    String.format(Locale.US, "%d%% (%.1f dB)", pct, volumeDb)
                } else {
                    "$pct%"
                }
            }

        @SuppressLint("InlinedApi")
        fun toBitPerfectState(): BitPerfectState.Active {
            val encoding = when (validBits) {
                16 -> AudioFormat.ENCODING_PCM_16BIT
                24 -> AudioFormat.ENCODING_PCM_24BIT_PACKED
                32 -> AudioFormat.ENCODING_PCM_32BIT
                else -> AudioFormat.ENCODING_PCM_16BIT
            }
            return BitPerfectState.Active(
                deviceName = deviceName,
                sampleRate = sampleRate,
                channelCount = channelCount,
                encoding = encoding,
                // Direct USB DAC always exposes a safe volume slider (DAC hardware volume
                // when supported, otherwise logarithmic software gain).
                isVolumeFixed = false
            )
        }
    }

    data class Fallback(
        val deviceName: String,
        val reason: String
    ) : UsbDacStatus()

    companion object {
        fun formatSampleRate(sampleRate: Int): String {
            return if (sampleRate >= 1000) {
                val khz = sampleRate / 1000.0
                val formatted = when (sampleRate) {
                    44100 -> "44.1"
                    48000 -> "48"
                    88200 -> "88.2"
                    96000 -> "96"
                    176400 -> "176.4"
                    192000 -> "192"
                    352800 -> "352.8"
                    384000 -> "384"
                    else -> {
                        val raw = String.format(Locale.US, "%.1f", khz)
                        if (raw.endsWith(".0")) raw.dropLast(2) else raw
                    }
                }
                "$formatted kHz"
            } else {
                "$sampleRate Hz"
            }
        }
    }
}
