package com.music.app.playback.usbdac

import androidx.media3.common.C
import dev.usbdac.RatePolicy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class UsbPcmConverterTest {

    @Test
    fun `pcm 16-bit little-endian fast path copies identically`() {
        val input = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x1234)
            putShort((-0x1234).toShort())
            putShort(Short.MAX_VALUE)
            putShort(Short.MIN_VALUE)
            flip()
        }
        val output = ByteBuffer.allocate(8)

        val frames = UsbPcmConverter.convert(
            input = input,
            encoding = C.ENCODING_PCM_16BIT,
            inputChannels = 2,
            outputSubslotBytes = 2,
            outputChannels = 2,
            output = output
        )

        assertEquals(2, frames)
        assertEquals(0, input.remaining())
        output.flip()
        assertArrayEquals(input.array(), output.array())
    }

    @Test
    fun `pcm 16-bit widens to 32-bit MSB-aligned container`() {
        val input = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x4000)
            putShort((-0x2000).toShort())
            flip()
        }
        val output = ByteBuffer.allocate(8)

        val frames = UsbPcmConverter.convert(
            input = input,
            encoding = C.ENCODING_PCM_16BIT,
            inputChannels = 2,
            outputSubslotBytes = 4,
            outputChannels = 2,
            output = output
        )

        assertEquals(1, frames)
        output.flip()
        output.order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x4000 shl 16, output.int)
        assertEquals((-0x2000) shl 16, output.int)
    }

    @Test
    fun `pcm 24-bit packed converts cleanly to 32-bit MSB-aligned`() {
        // Sample 0: +0x123456, Sample 1: -1 (0xFFFFFF)
        val input = ByteBuffer.wrap(
            byteArrayOf(
                0x56, 0x34, 0x12,
                0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte()
            )
        )
        val output = ByteBuffer.allocate(8)

        val frames = UsbPcmConverter.convert(
            input = input,
            encoding = C.ENCODING_PCM_24BIT,
            inputChannels = 2,
            outputSubslotBytes = 4,
            outputChannels = 2,
            output = output
        )

        assertEquals(1, frames)
        output.flip()
        output.order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x12345600, output.int)
        assertEquals(-256, output.int)
    }

    @Test
    fun `pcm float converts accurately to 24-bit packed and handles NaN`() {
        val input = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).apply {
            putFloat(1.0f)
            putFloat(-1.0f)
            putFloat(Float.NaN)
            flip()
        }
        val output = ByteBuffer.allocate(9)

        val frames = UsbPcmConverter.convert(
            input = input,
            encoding = C.ENCODING_PCM_FLOAT,
            inputChannels = 1,
            outputSubslotBytes = 3,
            outputChannels = 1,
            output = output
        )

        assertEquals(3, frames)
        output.flip()
        // +8388607 = 0x7FFFFF -> LE: FF FF 7F
        assertEquals(0xFF.toByte(), output.get())
        assertEquals(0xFF.toByte(), output.get())
        assertEquals(0x7F.toByte(), output.get())
        // -8388607 = 0x800001 -> LE: 01 00 80
        assertEquals(0x01.toByte(), output.get())
        assertEquals(0x00.toByte(), output.get())
        assertEquals(0x80.toByte(), output.get())
        // NaN -> 0
        assertEquals(0x00.toByte(), output.get())
        assertEquals(0x00.toByte(), output.get())
        assertEquals(0x00.toByte(), output.get())
    }

    @Test
    fun `mono input duplicates to stereo output`() {
        val input = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(1234)
            putShort(-5678)
            flip()
        }
        val output = ByteBuffer.allocate(8)

        val frames = UsbPcmConverter.convert(
            input = input,
            encoding = C.ENCODING_PCM_16BIT,
            inputChannels = 1,
            outputSubslotBytes = 2,
            outputChannels = 2,
            output = output
        )

        assertEquals(2, frames)
        output.flip()
        output.order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(1234.toShort(), output.short)
        assertEquals(1234.toShort(), output.short)
        assertEquals((-5678).toShort(), output.short)
        assertEquals((-5678).toShort(), output.short)
    }

    @Test
    fun `candidate planner rejects unsupported exact rate and orders lossless bit depths`() {
        val unsupported = UsbPcmConverter.buildCandidateRequests(
            sampleRate = 44100,
            channels = 2,
            sourceBits = 16,
            supportedRates = listOf(48000, 96000),
            supportedBitDepths = listOf(16, 24, 32),
            supportedChannels = listOf(2)
        )
        assertTrue(unsupported.isEmpty())

        val candidates = UsbPcmConverter.buildCandidateRequests(
            sampleRate = 96000,
            channels = 1,
            sourceBits = 24,
            supportedRates = listOf(44100, 48000, 96000),
            supportedBitDepths = listOf(16, 24, 32),
            supportedChannels = listOf(2)
        )
        assertEquals(2, candidates.size)
        assertEquals(2, candidates[0].channels)
        assertEquals(24, candidates[0].bitDepth)
        assertEquals(RatePolicy.EXACT, candidates[0].ratePolicy)
        assertEquals(32, candidates[1].bitDepth)
    }

    @Test
    fun `iem safe startup volume and hardware dB mapping stay bounded and usable`() {
        assertEquals(UsbPcmConverter.DEFAULT_SAFE_VOLUME, UsbPcmConverter.safeStartupLevel(null), 0.001f)
        assertEquals(UsbPcmConverter.MAX_COLD_START_VOLUME, UsbPcmConverter.safeStartupLevel(0.95f), 0.001f)
        assertEquals(0.20f, UsbPcmConverter.safeStartupLevel(0.20f), 0.001f)

        assertEquals(0f, UsbPcmConverter.fractionToSoftwareGain(0f), 0.0001f)
        assertEquals(1f, UsbPcmConverter.fractionToSoftwareGain(1f), 0.0001f)

        // Ultra-wide DAC (-127.5..0 dB) maps 0.30 to -42 dB instead of inaudible -89 dB
        val db30 = UsbPcmConverter.fractionToHardwareDb(0.30f, -127.5, 0.0)
        assertEquals(-42.0, db30, 0.01)
        assertEquals(0.0, UsbPcmConverter.fractionToHardwareDb(1.0f, -127.5, 6.0), 0.01)
        assertEquals(-127.5, UsbPcmConverter.fractionToHardwareDb(0.0f, -127.5, 0.0), 0.01)
        assertEquals(0.30f, UsbPcmConverter.hardwareDbToFraction(db30, -127.5, 0.0), 0.01f)
    }
}
