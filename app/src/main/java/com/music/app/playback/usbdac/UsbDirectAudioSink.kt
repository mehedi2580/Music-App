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

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import dev.usbdac.ClockReadbackPolicy
import dev.usbdac.DacConfig
import dev.usbdac.DacDeviceInfo
import dev.usbdac.DacErrorCode
import dev.usbdac.DacEvent
import dev.usbdac.DacException
import dev.usbdac.DacSession
import dev.usbdac.DacStream
import dev.usbdac.DacVolume
import dev.usbdac.HandBack
import dev.usbdac.QuirkPolicy
import dev.usbdac.StartupVolume
import dev.usbdac.StreamFormat
import dev.usbdac.StreamRequest
import dev.usbdac.StreamState
import dev.usbdac.UsbDac
import dev.usbdac.UsbQueueProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.abs

/**
 * Media3 [AudioSink] backed directly by `dev.usbdac` (libusb UAC 1/2 driver) for
 * bit-perfect USB DAC playback bypassing Android's AudioFlinger resampler.
 *
 * All [AudioSink] callbacks are invoked on ExoPlayer's playback thread.
 */
@OptIn(UnstableApi::class)
internal class UsbDirectAudioSink(
    context: Context,
    private val controller: UsbDacController
) : AudioSink {

    private val appContext = context.applicationContext
    private val eventScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var listener: AudioSink.Listener? = null
    private var audioAttributes: AudioAttributes = AudioAttributes.DEFAULT

    private var configuredFormat: Format? = null
    private var activeFormat: Format? = null
    private var session: DacSession? = null
    private var stream: DacStream? = null
    private var streamFormat: StreamFormat? = null
    private var openedDeviceId: Int = -1
    private var openedDeviceName: String = ""
    private var eventJob: Job? = null

    private var wireBuffer: ByteBuffer = ByteBuffer.allocateDirect(WIRE_BUFFER_BYTES).apply {
        limit(0)
    }

    private var writtenFrames: Long = 0L
    private var lastPlayedFrames: Long = 0L
    private var startMediaTimeUs: Long = C.TIME_UNSET
    private var startMediaTimeUsNeedsSync: Boolean = true
    private var lastReportedPositionUs: Long = AudioSink.CURRENT_POSITION_NOT_SET

    private var playing: Boolean = false
    private var streamPlaying: Boolean = false
    private var draining: Boolean = false
    private var drainCalledOnStream: Boolean = false
    private var drainDeadlineElapsedMs: Long = 0L
    private var ended: Boolean = false
    private var releasedWhilePaused: Boolean = false

    private var playbackHandler: Handler? = null
    private val idleReleaseRunnable = Runnable {
        if (!playing && session != null) {
            Log.i(TAG, "Releasing idle USB DAC back to Android while paused")
            closeSession(isDetached = false, publishIdle = true)
            releasedWhilePaused = true
        }
    }

    @Volatile
    private var deviceLost: Boolean = false

    @Volatile
    private var fatalFailure: String? = null

    val isDeviceLost: Boolean
        get() = deviceLost

    val lastFailureReason: String?
        get() = fatalFailure

    fun canAccept(format: Format): Boolean {
        if (!controller.isDirectUsbReady()) return false
        if (format.sampleMimeType != MimeTypes.AUDIO_RAW) return false
        if (!UsbPcmConverter.isSupportedEncoding(format.pcmEncoding)) return false
        return format.channelCount in 1..2 && format.sampleRate > 0
    }

    fun canAccept(config: AudioSink.AudioSinkConfig): Boolean {
        return preservesChannels(config) && canAccept(config.format)
    }

    fun canContinueGaplessly(format: Format): Boolean {
        val currentFmt = streamFormat ?: return false
        val currentInput = activeFormat ?: return false
        if (session == null || stream == null || deviceLost || fatalFailure != null || releasedWhilePaused) {
            return false
        }
        val sourceBits = UsbPcmConverter.sourceBits(format.pcmEncoding) ?: return false
        return currentInput.sampleRate == format.sampleRate &&
            currentInput.channelCount == format.channelCount &&
            currentInput.pcmEncoding == format.pcmEncoding &&
            currentFmt.sampleRate == format.sampleRate &&
            currentFmt.validBits >= sourceBits
    }

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
    }

    override fun supportsFormat(format: Format): Boolean = canAccept(format)

    override fun getFormatSupport(format: Format): Int {
        return if (canAccept(format)) {
            AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
        } else {
            AudioSink.SINK_FORMAT_UNSUPPORTED
        }
    }

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        capturePlaybackHandler()
        cancelIdleRelease()
        val format = audioSinkConfig.format
        if (!preservesChannels(audioSinkConfig)) {
            throw AudioSink.ConfigurationException("Channel remapping is not bit-perfect", format)
        }
        if (!canAccept(format)) {
            throw AudioSink.ConfigurationException("Direct USB DAC is unavailable", format)
        }

        val device = controller.currentReadyDevice()
            ?: throw AudioSink.ConfigurationException("No permitted USB DAC attached", format)
        val deviceId = device.device.deviceId

        // Fast path: keep current USB stream open across identical gapless tracks.
        if (openedDeviceId == deviceId && canContinueGaplessly(format)) {
            configuredFormat = format
            activeFormat = format
            draining = false
            drainCalledOnStream = false
            ended = false
            return
        }

        val sourceBits = UsbPcmConverter.sourceBits(format.pcmEncoding)
            ?: throw AudioSink.ConfigurationException("Unsupported PCM encoding ${format.pcmEncoding}", format)

        configuredFormat = format
        openOrReconfigure(device, format, sourceBits)
    }

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int
    ): Boolean {
        capturePlaybackHandler()
        cancelIdleRelease()

        val format = activeFormat ?: configuredFormat ?: return true
        checkFatalState(format)

        if (stream == null) {
            reopenAfterIdle(format)
        }
        val activeStream = stream ?: throw AudioSink.WriteException(0, format, false)
        val outFormat = streamFormat ?: throw AudioSink.WriteException(0, format, false)

        if (startMediaTimeUsNeedsSync) {
            val writtenUs = Util.sampleCountToDurationUs(writtenFrames, outFormat.sampleRate)
            if (startMediaTimeUs == C.TIME_UNSET) {
                startMediaTimeUs = presentationTimeUs - writtenUs
            } else {
                val expectedUs = startMediaTimeUs + writtenUs
                val deltaUs = presentationTimeUs - expectedUs
                if (abs(deltaUs) > DISCONTINUITY_THRESHOLD_US) {
                    startMediaTimeUs += deltaUs
                    listener?.onPositionDiscontinuity()
                }
            }
            startMediaTimeUsNeedsSync = false
        }

        // First flush any previously converted wire bytes that hit USB backpressure.
        if (wireBuffer.hasRemaining()) {
            pumpWireBuffer(activeStream, outFormat, format)
            if (wireBuffer.hasRemaining()) {
                return false
            }
        }

        while (buffer.hasRemaining()) {
            wireBuffer.clear()
            val framesConverted = UsbPcmConverter.convert(
                input = buffer,
                encoding = format.pcmEncoding,
                inputChannels = format.channelCount,
                outputSubslotBytes = outFormat.subslotBytes,
                outputChannels = outFormat.channels,
                output = wireBuffer
            )
            wireBuffer.flip()
            if (framesConverted <= 0) {
                break
            }
            pumpWireBuffer(activeStream, outFormat, format)
            if (wireBuffer.hasRemaining()) {
                // Keep remaining converted bytes in wireBuffer; if input still has bytes,
                // return false so ExoPlayer retries with the updated buffer position.
                break
            }
        }

        if (playing && !streamPlaying) {
            startStream(activeStream, format)
        }

        return !buffer.hasRemaining()
    }

    override fun play() {
        capturePlaybackHandler()
        cancelIdleRelease()
        playing = true
        val format = activeFormat ?: configuredFormat
        if (stream == null && releasedWhilePaused && format != null && controller.isDirectUsbReady()) {
            runCatching { reopenAfterIdle(format) }
                .onFailure { error ->
                    Log.w(TAG, "Failed to reopen USB DAC after pause", error)
                    fatalFailure = error.message ?: "USB reopen failed"
                }
        }
        val activeStream = stream
        if (activeStream != null && !streamPlaying && !deviceLost && fatalFailure == null) {
            runCatching {
                activeStream.play()
                streamPlaying = true
                listener?.onPositionAdvancing(System.currentTimeMillis())
            }.onFailure { error ->
                Log.w(TAG, "USB stream play failed", error)
                fatalFailure = error.message ?: "USB play failed"
            }
        }
    }

    override fun pause() {
        capturePlaybackHandler()
        playing = false
        streamPlaying = false
        val activeStream = stream
        if (activeStream != null && !deviceLost && fatalFailure == null) {
            runCatching { activeStream.pause() }
                .onFailure { Log.w(TAG, "USB stream pause failed", it) }
        }
        scheduleIdleRelease()
    }

    override fun handleDiscontinuity() {
        startMediaTimeUsNeedsSync = true
    }

    override fun playToEndOfStream() {
        draining = true
        val activeStream = stream
        val outFormat = streamFormat
        val format = activeFormat ?: configuredFormat
        if (activeStream == null || outFormat == null || format == null) {
            ended = true
            return
        }
        checkFatalState(format)
        if (wireBuffer.hasRemaining()) {
            pumpWireBuffer(activeStream, outFormat, format)
        }
        if (!wireBuffer.hasRemaining() && !drainCalledOnStream) {
            try {
                if (playing && !streamPlaying) {
                    activeStream.play()
                    streamPlaying = true
                }
                activeStream.drain()
                drainCalledOnStream = true
                val pendingFrames = (writtenFrames - lastPlayedFrames).coerceAtLeast(0L)
                val pendingMs = (pendingFrames * 1000L) / outFormat.sampleRate.coerceAtLeast(1)
                drainDeadlineElapsedMs = SystemClock.elapsedRealtime() + maxOf(pendingMs + 1500L, 2500L)
            } catch (error: DacException) {
                fatalFailure = describeDacError(error)
                throw AudioSink.WriteException(0, format, false)
            }
        }
        updateDrainCompletion(activeStream)
    }

    override fun isEnded(): Boolean {
        if (deviceLost || fatalFailure != null) return false
        val activeStream = stream
        if (activeStream == null) {
            return draining || ended
        }
        if (draining && !ended) {
            updateDrainCompletion(activeStream)
        }
        return ended
    }

    override fun hasPendingData(): Boolean {
        if (deviceLost || fatalFailure != null) return false
        val activeStream = stream ?: return false
        if (wireBuffer.hasRemaining()) return true
        val played = runCatching { activeStream.playedFrames }.getOrDefault(lastPlayedFrames)
        return played < writtenFrames || (draining && !ended)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val activeStream = stream
        val outFormat = streamFormat
        if (activeStream != null && outFormat != null && !deviceLost && fatalFailure == null) {
            val format = activeFormat ?: configuredFormat
            if (wireBuffer.hasRemaining() && format != null && playing) {
                runCatching { pumpWireBuffer(activeStream, outFormat, format) }
            }
            if (draining && !wireBuffer.hasRemaining() && !drainCalledOnStream) {
                runCatching {
                    activeStream.drain()
                    drainCalledOnStream = true
                    val pendingFrames = (writtenFrames - lastPlayedFrames).coerceAtLeast(0L)
                    val pendingMs = (pendingFrames * 1000L) / outFormat.sampleRate.coerceAtLeast(1)
                    drainDeadlineElapsedMs = SystemClock.elapsedRealtime() + maxOf(pendingMs + 1500L, 2500L)
                }
            }
            if (draining && !ended) {
                updateDrainCompletion(activeStream)
            }
            val rawPlayed = runCatching { activeStream.playedFrames }.getOrDefault(lastPlayedFrames)
            val confirmed = rawPlayed.coerceIn(lastPlayedFrames, writtenFrames)
            lastPlayedFrames = confirmed
            if (startMediaTimeUs != C.TIME_UNSET) {
                val positionUs = startMediaTimeUs + Util.sampleCountToDurationUs(confirmed, outFormat.sampleRate)
                lastReportedPositionUs = positionUs
                return positionUs
            }
        }
        return lastReportedPositionUs
    }

    override fun flush() {
        cancelIdleRelease()
        wireBuffer.clear()
        wireBuffer.limit(0)
        writtenFrames = 0L
        lastPlayedFrames = 0L
        startMediaTimeUs = C.TIME_UNSET
        startMediaTimeUsNeedsSync = true
        lastReportedPositionUs = AudioSink.CURRENT_POSITION_NOT_SET
        draining = false
        drainCalledOnStream = false
        drainDeadlineElapsedMs = 0L
        ended = false
        streamPlaying = false

        val activeStream = stream
        if (activeStream != null && !deviceLost && fatalFailure == null) {
            runCatching { activeStream.flush() }
                .onFailure { error ->
                    Log.w(TAG, "USB stream flush failed", error)
                    closeSession(isDetached = false, publishIdle = true)
                }
        } else if (deviceLost || fatalFailure != null) {
            closeSession(isDetached = deviceLost, publishIdle = true)
        }
    }

    override fun reset() {
        cancelIdleRelease()
        playing = false
        streamPlaying = false
        releasedWhilePaused = false
        configuredFormat = null
        activeFormat = null
        wireBuffer.clear()
        wireBuffer.limit(0)
        writtenFrames = 0L
        lastPlayedFrames = 0L
        startMediaTimeUs = C.TIME_UNSET
        startMediaTimeUsNeedsSync = true
        lastReportedPositionUs = AudioSink.CURRENT_POSITION_NOT_SET
        draining = false
        drainCalledOnStream = false
        drainDeadlineElapsedMs = 0L
        ended = false
        val wasDetached = deviceLost
        deviceLost = false
        fatalFailure = null
        closeSession(isDetached = wasDetached, publishIdle = true)
    }

    override fun release() {
        reset()
    }

    override fun getAudioTrackBufferSizeUs(): Long {
        val outFormat = streamFormat ?: return C.TIME_UNSET
        return (BUFFER_TARGET_MS.toLong() * 1000L).takeIf { outFormat.sampleRate > 0 } ?: C.TIME_UNSET
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) = Unit
    override fun getPlaybackParameters(): PlaybackParameters = PlaybackParameters.DEFAULT
    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) = Unit
    override fun getSkipSilenceEnabled(): Boolean = false
    override fun setAudioAttributes(audioAttributes: AudioAttributes) {
        this.audioAttributes = audioAttributes
    }
    override fun getAudioAttributes(): AudioAttributes = audioAttributes
    override fun setAudioSessionId(audioSessionId: Int) = Unit
    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) = Unit
    override fun setVolume(volume: Float) = Unit
    override fun enableTunnelingV21() = Unit
    override fun disableTunneling() = Unit

    private fun openOrReconfigure(device: DacDeviceInfo, format: Format, sourceBits: Int) {
        val deviceId = device.device.deviceId
        val deviceName = UsbDacController.displayNameFor(device)
        val existingSession = session
        val existingStream = stream

        deviceLost = false
        fatalFailure = null
        releasedWhilePaused = false

        // Attempt in-place stream reconfiguration when switching sample rates on the same DAC.
        if (existingSession != null && existingStream != null && openedDeviceId == deviceId) {
            val candidates = buildCandidates(existingSession, format, sourceBits)
            if (candidates.isEmpty()) {
                closeSession(isDetached = false, publishIdle = false)
                controller.publishInactive(
                    fallbackReason = "${UsbDacStatus.formatSampleRate(format.sampleRate)} unsupported by DAC"
                )
                throw AudioSink.ConfigurationException("DAC does not support ${format.sampleRate} Hz", format)
            }
            try {
                val reconf = existingSession.reconfigureCandidates(
                    existingStream,
                    candidates.take(MAX_RECONFIGURE_CANDIDATES),
                    RECONFIGURE_DRAIN_TIMEOUT_MS
                )
                if (!reconf.rolledBack) {
                    val newStream = reconf.stream
                    stream = newStream
                    streamFormat = newStream.format
                    activeFormat = format
                    resetFrameCounters(keepLastPosition = false)
                    applyInitialVolumeAndPublish(existingSession, newStream, deviceId, deviceName)
                    return
                } else {
                    runCatching { reconf.stream.close() }
                }
            } catch (error: DacException) {
                Log.w(TAG, "USB DAC reconfigure failed; reopening cleanly", error)
            }
            closeSession(isDetached = false, publishIdle = false)
        } else if (existingSession != null) {
            closeSession(isDetached = false, publishIdle = false)
        }

        val config = buildDacConfig()
        val openedSession = try {
            UsbDac.open(appContext, device, config)
        } catch (error: DacException) {
            val reason = describeDacError(error)
            Log.w(TAG, "Unable to open USB DAC $deviceName: $reason", error)
            controller.publishInactive(fallbackReason = reason)
            throw AudioSink.ConfigurationException(reason, format)
        } catch (error: Throwable) {
            val reason = error.message ?: "USB DAC open failed"
            Log.w(TAG, "Unexpected error opening USB DAC $deviceName", error)
            controller.publishInactive(fallbackReason = reason)
            throw AudioSink.ConfigurationException(reason, format)
        }

        val candidates = buildCandidates(openedSession, format, sourceBits)
        if (candidates.isEmpty()) {
            safeCloseSession(openedSession, null, isDetached = false)
            val reason = "${UsbDacStatus.formatSampleRate(format.sampleRate)} unsupported by DAC"
            controller.publishInactive(fallbackReason = reason)
            throw AudioSink.ConfigurationException(reason, format)
        }

        val openedStream = try {
            negotiateAndOpenStream(openedSession, candidates)
        } catch (error: DacException) {
            safeCloseSession(openedSession, null, isDetached = false)
            val reason = describeDacError(error)
            Log.w(TAG, "Unable to open USB stream on $deviceName: $reason", error)
            controller.publishInactive(fallbackReason = reason)
            throw AudioSink.ConfigurationException(reason, format)
        } catch (error: Throwable) {
            safeCloseSession(openedSession, null, isDetached = false)
            val reason = error.message ?: "USB stream failed"
            controller.publishInactive(fallbackReason = reason)
            throw AudioSink.ConfigurationException(reason, format)
        }

        session = openedSession
        stream = openedStream
        streamFormat = openedStream.format
        openedDeviceId = deviceId
        openedDeviceName = deviceName
        activeFormat = format
        resetFrameCounters(keepLastPosition = false)
        observeSessionEvents(openedSession, openedSession.volume, deviceId)
        applyInitialVolumeAndPublish(openedSession, openedStream, deviceId, deviceName)
    }

    private fun reopenAfterIdle(format: Format) {
        val device = controller.currentReadyDevice()
            ?: throw AudioSink.InitializationException(
                "USB DAC unavailable on resume",
                android.media.AudioTrack.STATE_UNINITIALIZED,
                format,
                /* isRecoverable = */ true,
                IllegalStateException("USB DAC unavailable on resume")
            )
        val sourceBits = UsbPcmConverter.sourceBits(format.pcmEncoding)
            ?: throw AudioSink.InitializationException(
                "Unsupported PCM encoding",
                android.media.AudioTrack.STATE_UNINITIALIZED,
                format,
                /* isRecoverable = */ false,
                IllegalStateException("Unsupported PCM encoding")
            )
        val resumePositionUs = lastReportedPositionUs
        try {
            openOrReconfigure(device, format, sourceBits)
            if (resumePositionUs != AudioSink.CURRENT_POSITION_NOT_SET) {
                startMediaTimeUs = resumePositionUs
                startMediaTimeUsNeedsSync = false
                lastReportedPositionUs = resumePositionUs
            }
        } catch (error: AudioSink.ConfigurationException) {
            throw AudioSink.InitializationException(
                error.message ?: "USB DAC reopen failed",
                android.media.AudioTrack.STATE_UNINITIALIZED,
                format,
                /* isRecoverable = */ true,
                error
            )
        }
    }

    private fun applyInitialVolumeAndPublish(
        activeSession: DacSession,
        activeStream: DacStream,
        deviceId: Int,
        deviceName: String
    ) {
        val startLevel = controller.resolveStartupVolume()
        val dacVolume = activeSession.volume
        var initialDb: Double? = null
        val hasHardwareVol = dacVolume != null

        if (dacVolume != null) {
            val range = dacVolume.range
            val db = UsbPcmConverter.fractionToHardwareDb(startLevel, range.minDb, range.maxDb)
            initialDb = db
            runCatching {
                if (dacVolume.hasMute) dacVolume.setMute(startLevel <= 0f)
                dacVolume.setDb(db)
            }.onFailure { Log.w(TAG, "Unable to set initial hardware DAC volume", it) }

            controller.attachActiveVolumeControl(object : UsbDacController.ActiveVolumeControl {
                override val hasHardwareVolume: Boolean = true
                override fun applyFraction(fraction: Float): Double {
                    val targetDb = UsbPcmConverter.fractionToHardwareDb(fraction, range.minDb, range.maxDb)
                    if (dacVolume.hasMute) {
                        runCatching { dacVolume.setMute(fraction <= 0f) }
                    }
                    dacVolume.setDb(targetDb)
                    return targetDb
                }
            })
        } else {
            val gain = UsbPcmConverter.fractionToSoftwareGain(startLevel)
            runCatching { activeStream.setSoftwareGain(gain) }
                .onFailure { Log.w(TAG, "Unable to set initial software DAC gain", it) }

            controller.attachActiveVolumeControl(object : UsbDacController.ActiveVolumeControl {
                override val hasHardwareVolume: Boolean = false
                override fun applyFraction(fraction: Float): Double? {
                    activeStream.setSoftwareGain(UsbPcmConverter.fractionToSoftwareGain(fraction))
                    return null
                }
            })
        }

        val verified = runCatching { activeStream.bitPerfect.value.isVerified }.getOrDefault(false)
        controller.publishActive(
            deviceId = deviceId,
            deviceName = deviceName,
            format = activeStream.format,
            isBitPerfectVerified = verified,
            hasHardwareVolume = hasHardwareVol,
            volumeLevel = startLevel,
            volumeDb = initialDb
        )
    }

    private fun observeSessionEvents(
        activeSession: DacSession,
        dacVolume: DacVolume?,
        deviceId: Int
    ) {
        eventJob?.cancel()
        eventJob = eventScope.launch {
            activeSession.events.collect { event ->
                when (event) {
                    is DacEvent.DeviceLost -> {
                        deviceLost = true
                        controller.onDeviceLostDuringPlayback(deviceId)
                    }

                    is DacEvent.StreamFailed -> {
                        val detail = describeDacError(event.error)
                        Log.w(TAG, "USB DAC stream event failure: $detail")
                        fatalFailure = detail
                    }

                    is DacEvent.BitPerfectChanged -> {
                        controller.updateActiveMetadata(isBitPerfectVerified = event.bitPerfect)
                    }

                    is DacEvent.VolumeChanged -> {
                        if (dacVolume != null) {
                            val range = dacVolume.range
                            val frac = UsbPcmConverter.hardwareDbToFraction(
                                event.state.db,
                                range.minDb,
                                range.maxDb
                            )
                            controller.updateActiveMetadata(
                                volumeLevel = frac,
                                volumeDb = event.state.db
                            )
                        }
                    }

                    else -> Unit
                }
            }
        }
    }

    private fun pumpWireBuffer(
        activeStream: DacStream,
        outFormat: StreamFormat,
        format: Format
    ) {
        val frameBytes = outFormat.bytesPerFrame
        if (frameBytes <= 0) return
        while (wireBuffer.hasRemaining()) {
            val alignedBytes = (wireBuffer.remaining() / frameBytes) * frameBytes
            if (alignedBytes <= 0) {
                wireBuffer.compact()
                wireBuffer.flip()
                break
            }
            val slice = wireBuffer.duplicate()
            slice.limit(slice.position() + alignedBytes)
            val writtenBytes = try {
                activeStream.write(slice)
            } catch (error: DacException) {
                if (error.code == DacErrorCode.DEVICE_LOST) {
                    deviceLost = true
                    controller.onDeviceLostDuringPlayback(openedDeviceId)
                } else {
                    fatalFailure = describeDacError(error)
                }
                throw AudioSink.WriteException(0, format, false)
            } catch (error: IllegalStateException) {
                fatalFailure = error.message ?: "USB stream closed"
                throw AudioSink.WriteException(0, format, false)
            }
            if (writtenBytes <= 0) {
                break
            }
            wireBuffer.position(wireBuffer.position() + writtenBytes)
            writtenFrames += writtenBytes / frameBytes
        }
        if (!wireBuffer.hasRemaining()) {
            wireBuffer.clear()
            wireBuffer.limit(0)
        }
    }

    private fun startStream(activeStream: DacStream, format: Format) {
        try {
            activeStream.play()
            streamPlaying = true
            listener?.onPositionAdvancing(System.currentTimeMillis())
        } catch (error: DacException) {
            if (error.code == DacErrorCode.DEVICE_LOST) {
                deviceLost = true
                controller.onDeviceLostDuringPlayback(openedDeviceId)
            } else {
                fatalFailure = describeDacError(error)
            }
            throw AudioSink.WriteException(0, format, false)
        }
    }

    private fun checkFatalState(format: Format) {
        if (deviceLost || fatalFailure != null) {
            throw AudioSink.WriteException(0, format, false)
        }
        val state = stream?.state?.value
        if (state == StreamState.FAILED) {
            fatalFailure = "USB stream failed"
            throw AudioSink.WriteException(0, format, false)
        }
    }

    private fun updateDrainCompletion(activeStream: DacStream) {
        if (wireBuffer.hasRemaining() || !drainCalledOnStream) return
        val state = activeStream.state.value
        val timedOut = drainDeadlineElapsedMs > 0L && SystemClock.elapsedRealtime() >= drainDeadlineElapsedMs
        val isDrained = runCatching { activeStream.isDrained }.getOrDefault(false)
        if (isDrained || state == StreamState.DRAINED || state == StreamState.CLOSED || timedOut) {
            ended = true
        }
    }

    private fun resetFrameCounters(keepLastPosition: Boolean) {
        wireBuffer.clear()
        wireBuffer.limit(0)
        writtenFrames = 0L
        lastPlayedFrames = 0L
        draining = false
        drainCalledOnStream = false
        drainDeadlineElapsedMs = 0L
        ended = false
        streamPlaying = false
        if (!keepLastPosition) {
            startMediaTimeUs = C.TIME_UNSET
            startMediaTimeUsNeedsSync = true
            lastReportedPositionUs = AudioSink.CURRENT_POSITION_NOT_SET
        }
    }

    private fun closeSession(isDetached: Boolean, publishIdle: Boolean) {
        eventJob?.cancel()
        eventJob = null
        val closingStream = stream
        val closingSession = session
        stream = null
        session = null
        streamFormat = null
        openedDeviceId = -1
        openedDeviceName = ""
        streamPlaying = false

        if (closingSession != null || closingStream != null) {
            safeCloseSession(closingSession, closingStream, isDetached)
        }
        if (publishIdle) {
            controller.publishInactive(
                fallbackReason = if (isDetached) null else fatalFailure
            )
        }
    }

    private fun safeCloseSession(
        closingSession: DacSession?,
        closingStream: DacStream?,
        isDetached: Boolean
    ) {
        val task = FutureTask {
            runCatching { closingStream?.close() }
            runCatching {
                closingSession?.close(if (isDetached) HandBack.KEEP else HandBack.RESTORE_ORIGINAL)
            }
        }
        Thread(task, "Music-UsbDac-Close").apply { isDaemon = true }.start()
        try {
            task.get(HANDBACK_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            Log.w(TAG, "USB DAC handback timed out after ${HANDBACK_TIMEOUT_MS}ms")
        } catch (_: ExecutionException) {
            Log.w(TAG, "USB DAC handback failed")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun negotiateAndOpenStream(
        activeSession: DacSession,
        candidates: List<StreamRequest>
    ): DacStream {
        var lastUnsupported: DacException? = null
        var negotiated: StreamFormat? = null
        for (request in candidates) {
            try {
                negotiated = activeSession.negotiate(request)
                break
            } catch (error: DacException) {
                if (error.code == DacErrorCode.UNSUPPORTED) {
                    lastUnsupported = error
                    continue
                }
                throw error
            }
        }
        val chosen = negotiated
            ?: throw lastUnsupported ?: DacException(DacErrorCode.UNSUPPORTED, "No supported PCM format")
        return activeSession.openStream(chosen)
    }

    private fun buildCandidates(
        activeSession: DacSession,
        format: Format,
        sourceBits: Int
    ): List<StreamRequest> {
        val caps = activeSession.capabilities
        return UsbPcmConverter.buildCandidateRequests(
            sampleRate = format.sampleRate,
            channels = format.channelCount,
            sourceBits = sourceBits,
            supportedRates = caps.pcmSampleRates,
            supportedBitDepths = caps.pcmBitDepths,
            supportedChannels = caps.channelCounts
        )
    }

    private fun buildDacConfig(): DacConfig {
        val base = DacConfig(
            bufferTargetMs = BUFFER_TARGET_MS,
            bufferCapacityMs = BUFFER_CAPACITY_MS,
            startThresholdMs = START_THRESHOLD_MS,
            processingBufferTargetMs = BUFFER_TARGET_MS,
            requireVerifiedRate = false,
            startupVolume = StartupVolume.Attenuate(),
            handBack = HandBack.RESTORE_ORIGINAL,
            adaptiveQueue = true,
            quirkPolicy = QuirkPolicy.SOURCE_BACKED,
            clockReadbackPolicy = ClockReadbackPolicy.ALLOW_UNUSABLE_AFTER_SUCCESSFUL_SET
        )
        return base.withUsbQueueProfile(UsbQueueProfile.BALANCED).copy(
            busQueueMs = BUS_QUEUE_MS,
            transfersInFlight = TRANSFERS_IN_FLIGHT
        )
    }

    private fun preservesChannels(config: AudioSink.AudioSinkConfig): Boolean {
        val mapping = config.outputChannelMapping ?: return true
        return mapping.length() == config.format.channelCount &&
            (0 until mapping.length()).all { mapping[it] == it }
    }

    private fun capturePlaybackHandler() {
        if (playbackHandler == null) {
            Looper.myLooper()?.let { playbackHandler = Handler(it) }
        }
    }

    private fun scheduleIdleRelease() {
        cancelIdleRelease()
        if (session != null) {
            playbackHandler?.postDelayed(idleReleaseRunnable, IDLE_RELEASE_DELAY_MS)
        }
    }

    private fun cancelIdleRelease() {
        playbackHandler?.removeCallbacks(idleReleaseRunnable)
    }

    private fun describeDacError(error: DacException): String {
        return when (error.code) {
            DacErrorCode.PERMISSION_DENIED -> "USB permission denied"
            DacErrorCode.BUSY, DacErrorCode.EXCLUSIVE_UNAVAILABLE -> "USB DAC is busy"
            DacErrorCode.UNSUPPORTED -> "Format unsupported by DAC"
            DacErrorCode.DEVICE_LOST -> "USB DAC disconnected"
            else -> error.detail.takeIf { it.isNotBlank() } ?: error.code.name
        }
    }

    companion object {
        private const val TAG = "UsbDirectAudioSink"
        private const val WIRE_BUFFER_BYTES = 64 * 1024
        private const val BUFFER_TARGET_MS = 400
        private const val BUFFER_CAPACITY_MS = 800
        private const val START_THRESHOLD_MS = 80
        private const val BUS_QUEUE_MS = 32
        private const val TRANSFERS_IN_FLIGHT = 16
        private const val RECONFIGURE_DRAIN_TIMEOUT_MS = 3_000L
        private const val MAX_RECONFIGURE_CANDIDATES = 4
        private const val HANDBACK_TIMEOUT_MS = 850L
        private const val IDLE_RELEASE_DELAY_MS = 4_000L
        private const val DISCONTINUITY_THRESHOLD_US = 200_000L
    }
}
