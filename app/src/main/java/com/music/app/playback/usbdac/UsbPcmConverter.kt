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

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import dev.usbdac.RatePolicy
import dev.usbdac.StreamRequest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.math.round

/**
 * Pure PCM format packing, stream candidate planning, and perceptual volume
 * mapping utilities for Direct USB DAC (`dev.usbdac`) output.
 */
@OptIn(UnstableApi::class)
object UsbPcmConverter {

    /** Conservative IEM-safe default volume level (30%). */
    const val DEFAULT_SAFE_VOLUME = 0.30f

    /** Maximum level restored automatically on cold USB plug-in / session open (40%). */
    const val MAX_COLD_START_VOLUME = 0.40f

    /** Minimum usable audible span mapped across the 0..1 hardware volume slider (dB). */
    private const val HARDWARE_VOLUME_SPAN_DB = 60.0

    /**
     * Bit depth required to carry [pcmEncoding] without loss, or `null` if unsupported.
     * Media3/Android decoders emit 24-bit FLAC/ALAC audio as [C.ENCODING_PCM_FLOAT],
     * so float maps to 24-bit integer output.
     */
    fun sourceBits(pcmEncoding: Int): Int? = when (pcmEncoding) {
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 16
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 24
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> 32
        else -> null
    }

    fun bytesPerSample(pcmEncoding: Int): Int = when (pcmEncoding) {
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 2
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 3
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 4
        else -> 0
    }

    fun isSupportedEncoding(pcmEncoding: Int): Boolean = sourceBits(pcmEncoding) != null

    /**
     * Builds ordered exact-rate [StreamRequest] candidates for negotiating with `dev.usbdac`.
     * Prefers exact bit depth and channel count first, widening bit depth (e.g. 16 -> 24 -> 32)
     * or duplicating mono to stereo if the DAC only exposes wider/stereo alternates.
     *
     * Returns an empty list if [supportedRates] is non-empty and does not include [sampleRate],
     * allowing the router to fall back cleanly instead of resampling.
     */
    fun buildCandidateRequests(
        sampleRate: Int,
        channels: Int,
        sourceBits: Int,
        supportedRates: List<Int>,
        supportedBitDepths: List<Int>,
        supportedChannels: List<Int>
    ): List<StreamRequest> {
        if (sampleRate <= 0 || channels !in 1..2) return emptyList()
        if (supportedRates.isNotEmpty() && sampleRate !in supportedRates) return emptyList()

        val channelCandidates = buildList {
            if (supportedChannels.isEmpty()) {
                add(channels)
                if (channels == 1) add(2)
            } else {
                if (channels in supportedChannels) add(channels)
                if (channels == 1 && 2 in supportedChannels) add(2)
            }
        }
        if (channelCandidates.isEmpty()) return emptyList()

        val bitCandidates = if (supportedBitDepths.isEmpty()) {
            listOf(sourceBits, 24, 32, 16)
                .filter { it >= sourceBits }
                .distinct()
                .sorted()
        } else {
            val lossless = supportedBitDepths
                .filter { it >= sourceBits && it in setOf(16, 24, 32) }
                .distinct()
                .sorted()
            if (lossless.isNotEmpty()) {
                lossless
            } else {
                // If a 32-bit source meets a 24-bit max DAC, allow highest precision available.
                supportedBitDepths
                    .filter { it in setOf(16, 24, 32) }
                    .distinct()
                    .sortedDescending()
            }
        }
        if (bitCandidates.isEmpty()) return emptyList()

        val requests = ArrayList<StreamRequest>(channelCandidates.size * bitCandidates.size)
        for (ch in channelCandidates) {
            for (bits in bitCandidates) {
                requests += StreamRequest.pcm(
                    sampleRate = sampleRate,
                    channels = ch,
                    bitDepth = bits,
                    ratePolicy = RatePolicy.EXACT
                )
            }
        }
        return requests
    }

    /**
     * Converts as many whole PCM frames as fit from [input] into [output] using the
     * little-endian integer wire container defined by [outputSubslotBytes] (2, 3, or 4 bytes).
     * Advances both buffers' positions and returns the number of converted frames.
     */
    fun convert(
        input: ByteBuffer,
        encoding: Int,
        inputChannels: Int,
        outputSubslotBytes: Int,
        outputChannels: Int,
        output: ByteBuffer
    ): Int {
        val inBytes = bytesPerSample(encoding)
        require(inBytes > 0) { "Unsupported PCM encoding: $encoding" }
        require(outputSubslotBytes in 2..4) { "Unsupported output subslot bytes: $outputSubslotBytes" }
        require(outputChannels == inputChannels || (inputChannels == 1 && outputChannels == 2)) {
            "Unsupported channel conversion: $inputChannels -> $outputChannels"
        }

        val inFrameBytes = inBytes * inputChannels
        val outFrameBytes = outputSubslotBytes * outputChannels
        val frames = minOf(
            input.remaining() / inFrameBytes,
            output.remaining() / outFrameBytes
        )
        if (frames <= 0) return 0

        val savedOrder = input.order()
        val bigEndian = isBigEndian(encoding)
        output.order(ByteOrder.LITTLE_ENDIAN)
        try {
            // Fast path: identical little-endian integer layout and channel count.
            if (outputChannels == inputChannels &&
                !bigEndian &&
                inBytes == outputSubslotBytes &&
                encoding != C.ENCODING_PCM_FLOAT
            ) {
                val byteCount = frames * inFrameBytes
                val slice = input.duplicate()
                slice.limit(input.position() + byteCount)
                output.put(slice)
                input.position(input.position() + byteCount)
                return frames
            }

            input.order(if (bigEndian) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN)
            val duplicateMono = inputChannels == 1 && outputChannels == 2
            repeat(frames * inputChannels) {
                // Normalize every sample to left-aligned signed 32-bit integer (MSB-aligned).
                val sample32 = when (encoding) {
                    C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN ->
                        input.short.toInt() shl 16

                    C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN ->
                        read24Signed(input, bigEndian) shl 8

                    C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN ->
                        input.int

                    C.ENCODING_PCM_FLOAT ->
                        floatTo24Signed(input.float) shl 8

                    else -> error("Unsupported PCM encoding: $encoding")
                }
                putSample(output, sample32, outputSubslotBytes)
                if (duplicateMono) {
                    putSample(output, sample32, outputSubslotBytes)
                }
            }
            return frames
        } finally {
            input.order(savedOrder)
        }
    }

    /**
     * Computes a safe IEM startup level capped to [MAX_COLD_START_VOLUME] when opening a DAC.
     */
    fun safeStartupLevel(savedLevel: Float?): Float {
        return (savedLevel ?: DEFAULT_SAFE_VOLUME).coerceIn(0.05f, MAX_COLD_START_VOLUME)
    }

    /**
     * Perceptual 60 dB logarithmic gain curve for software volume fallback (1.0f = exact unity).
     */
    fun fractionToSoftwareGain(fraction: Float): Float {
        val clamped = fraction.coerceIn(0f, 1f)
        return when {
            clamped <= 0f -> 0f
            clamped >= 1f -> 1f
            else -> 10.0.pow((clamped - 1.0) * 3.0).toFloat()
        }
    }

    /**
     * Maps a 0..1 UI slider fraction onto a DAC hardware volume range in dB.
     * Caps the ceiling at 0.0 dB (unity) when possible to avoid digital clipping and clamps
     * the interactive floor to 60 dB below ceiling so ultra-wide DACs (-127.5..0 dB) remain
     * smoothly usable across the whole slider.
     */
    fun fractionToHardwareDb(fraction: Float, minDb: Double, maxDb: Double): Double {
        val clamped = fraction.coerceIn(0f, 1f)
        if (maxDb <= minDb) return minDb
        if (clamped <= 0f) return minDb
        val ceilingDb = if (maxDb > 0.0 && minDb <= 0.0) 0.0 else maxDb
        val floorDb = maxOf(minDb, ceilingDb - HARDWARE_VOLUME_SPAN_DB)
        if (clamped >= 1f) return ceilingDb
        return (floorDb + clamped * (ceilingDb - floorDb)).coerceIn(minDb, ceilingDb)
    }

    /**
     * Inverse of [fractionToHardwareDb] for reflecting external DAC knob changes in UI.
     */
    fun hardwareDbToFraction(db: Double, minDb: Double, maxDb: Double): Float {
        if (maxDb <= minDb) return 1f
        val ceilingDb = if (maxDb > 0.0 && minDb <= 0.0) 0.0 else maxDb
        val floorDb = maxOf(minDb, ceilingDb - HARDWARE_VOLUME_SPAN_DB)
        if (db <= floorDb) return if (db <= minDb) 0f else 0.01f
        if (db >= ceilingDb) return 1f
        return ((db - floorDb) / (ceilingDb - floorDb)).toFloat().coerceIn(0f, 1f)
    }

    private fun isBigEndian(encoding: Int): Boolean = when (encoding) {
        C.ENCODING_PCM_16BIT_BIG_ENDIAN,
        C.ENCODING_PCM_24BIT_BIG_ENDIAN,
        C.ENCODING_PCM_32BIT_BIG_ENDIAN -> true
        else -> false
    }

    private fun read24Signed(input: ByteBuffer, bigEndian: Boolean): Int {
        val b0 = input.get().toInt()
        val b1 = input.get().toInt()
        val b2 = input.get().toInt()
        return if (bigEndian) {
            (b0 shl 16) or ((b1 and 0xFF) shl 8) or (b2 and 0xFF)
        } else {
            (b2 shl 16) or ((b1 and 0xFF) shl 8) or (b0 and 0xFF)
        }
    }

    private fun floatTo24Signed(value: Float): Int {
        if (value.isNaN()) return 0
        val scaled = round(value.toDouble() * 8_388_607.0)
        return scaled.coerceIn(-8_388_608.0, 8_388_607.0).toInt()
    }

    private fun putSample(output: ByteBuffer, sample32: Int, subslotBytes: Int) {
        when (subslotBytes) {
            2 -> output.putShort((sample32 shr 16).toShort())
            3 -> {
                output.put((sample32 shr 8).toByte())
                output.put((sample32 shr 16).toByte())
                output.put((sample32 shr 24).toByte())
            }
            4 -> output.putInt(sample32)
        }
    }
}
