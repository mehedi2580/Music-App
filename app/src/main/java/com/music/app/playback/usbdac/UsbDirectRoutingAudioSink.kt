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

import android.media.AudioDeviceInfo
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.media3.common.AudioAttributes
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioOffloadSupport
import androidx.media3.exoplayer.audio.AudioOutputProvider
import androidx.media3.exoplayer.audio.AudioSink
import java.nio.ByteBuffer

/**
 * Routing [AudioSink] that transparently delegates to [normal] (`DefaultAudioSink`)
 * whenever Direct USB DAC mode is off or unavailable, and routes eligible bit-perfect
 * PCM streams to [direct] (`dev.usbdac`) with automatic fallback to [normal] on error.
 */
@OptIn(UnstableApi::class)
internal class UsbDirectRoutingAudioSink(
    private val normal: AudioSink,
    private val direct: UsbDirectAudioSink,
    private val controller: UsbDacController
) : AudioSink {

    private var active: AudioSink = normal
    private var activeConfig: AudioSink.AudioSinkConfig? = null
    private var playbackParameters: PlaybackParameters = PlaybackParameters.DEFAULT
    private var playing: Boolean = false
    private var handedOffToNormal: Boolean = false

    private val isDefaultSpeedAndPitch: Boolean
        get() = playbackParameters.speed == 1f && playbackParameters.pitch == 1f

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        activeConfig = audioSinkConfig
        handedOffToNormal = false

        val wantsDirect = isDefaultSpeedAndPitch && direct.canAccept(audioSinkConfig)
        if (wantsDirect) {
            if (active === normal) {
                normal.reset()
            }
            try {
                direct.configure(audioSinkConfig)
                active = direct
                if (playing) active.play()
                return
            } catch (error: AudioSink.ConfigurationException) {
                Log.i(TAG, "Direct USB DAC declined format; falling back to standard AudioSink: ${error.message}")
                direct.reset()
            }
        } else if (active === direct) {
            direct.reset()
        }

        active = normal
        normal.configure(audioSinkConfig)
        if (playing) active.play()
    }

    override fun handleBuffer(
        buffer: ByteBuffer,
        presentationTimeUs: Long,
        encodedAccessUnitCount: Int
    ): Boolean {
        if (active === direct) {
            try {
                return direct.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            } catch (error: AudioSink.InitializationException) {
                fallbackToNormal(error)
            } catch (error: AudioSink.WriteException) {
                fallbackToNormal(error)
            }
        }
        return normal.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun playToEndOfStream() {
        if (active === direct) {
            try {
                direct.playToEndOfStream()
                return
            } catch (error: AudioSink.WriteException) {
                fallbackToNormal(error)
            }
        }
        normal.playToEndOfStream()
    }

    override fun isEnded(): Boolean = active.isEnded()

    override fun hasPendingData(): Boolean = active.hasPendingData()

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        if (active === direct) {
            val pos = direct.getCurrentPositionUs(sourceEnded)
            if (direct.isDeviceLost || direct.lastFailureReason != null) {
                fallbackToNormal(IllegalStateException(direct.lastFailureReason ?: "USB DAC disconnected"))
                return pos
            }
            return pos
        }
        return normal.getCurrentPositionUs(sourceEnded)
    }

    override fun play() {
        playing = true
        active.play()
    }

    override fun pause() {
        playing = false
        active.pause()
    }

    override fun flush() {
        handedOffToNormal = false
        active.flush()
    }

    override fun reset() {
        playing = false
        handedOffToNormal = false
        activeConfig = null
        normal.reset()
        direct.reset()
        active = normal
    }

    override fun release() {
        playing = false
        handedOffToNormal = false
        activeConfig = null
        normal.release()
        direct.release()
        active = normal
    }

    override fun handleDiscontinuity() {
        active.handleDiscontinuity()
    }

    override fun supportsFormat(format: Format): Boolean {
        return (isDefaultSpeedAndPitch && direct.canAccept(format)) || normal.supportsFormat(format)
    }

    override fun getFormatSupport(format: Format): Int {
        // Answer directly when Direct USB DAC is ready so MediaCodec/FFmpeg FLAC decoders
        // keep 24-bit float/PCM precision instead of truncating to 16-bit.
        if (isDefaultSpeedAndPitch && direct.canAccept(format)) {
            return AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
        }
        return normal.getFormatSupport(format)
    }

    override fun getFormatOffloadSupport(format: Format): AudioOffloadSupport {
        if (controller.isDirectUsbReady()) {
            return AudioOffloadSupport.DEFAULT_UNSUPPORTED
        }
        return normal.getFormatOffloadSupport(format)
    }

    override fun getAudioTrackBufferSizeUs(): Long = active.getAudioTrackBufferSizeUs()

    override fun getPlaybackParameters(): PlaybackParameters = playbackParameters

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        this.playbackParameters = playbackParameters
        normal.setPlaybackParameters(playbackParameters)
        direct.setPlaybackParameters(playbackParameters)
    }

    override fun getSkipSilenceEnabled(): Boolean = active.skipSilenceEnabled

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        normal.setSkipSilenceEnabled(skipSilenceEnabled)
        direct.setSkipSilenceEnabled(skipSilenceEnabled)
    }

    override fun getAudioAttributes(): AudioAttributes? = normal.audioAttributes

    override fun getAudioCapabilities(): AudioCapabilities? = normal.audioCapabilities

    override fun setListener(listener: AudioSink.Listener) {
        normal.setListener(listener)
        direct.setListener(listener)
    }

    override fun setPlayerId(playerId: PlayerId?) {
        normal.setPlayerId(playerId)
        direct.setPlayerId(playerId)
    }

    override fun setClock(clock: Clock) {
        normal.setClock(clock)
        direct.setClock(clock)
    }

    override fun setAudioAttributes(audioAttributes: AudioAttributes) {
        normal.setAudioAttributes(audioAttributes)
        direct.setAudioAttributes(audioAttributes)
    }

    override fun setAudioSessionId(audioSessionId: Int) {
        normal.setAudioSessionId(audioSessionId)
        direct.setAudioSessionId(audioSessionId)
    }

    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) {
        normal.setAuxEffectInfo(auxEffectInfo)
        direct.setAuxEffectInfo(auxEffectInfo)
    }

    override fun setPreferredDevice(audioDeviceInfo: AudioDeviceInfo?) {
        normal.setPreferredDevice(audioDeviceInfo)
        direct.setPreferredDevice(audioDeviceInfo)
    }

    override fun setVirtualDeviceId(virtualDeviceId: Int) {
        normal.setVirtualDeviceId(virtualDeviceId)
        direct.setVirtualDeviceId(virtualDeviceId)
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        normal.setOutputStreamOffsetUs(outputStreamOffsetUs)
        direct.setOutputStreamOffsetUs(outputStreamOffsetUs)
    }

    override fun setVolume(volume: Float) {
        normal.setVolume(volume)
        direct.setVolume(volume)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun setOffloadMode(offloadMode: Int) {
        normal.setOffloadMode(offloadMode)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun setOffloadDelayPadding(delayInFrames: Int, paddingInFrames: Int) {
        normal.setOffloadDelayPadding(delayInFrames, paddingInFrames)
    }

    override fun setAudioOutputProvider(audioOutputProvider: AudioOutputProvider) {
        normal.setAudioOutputProvider(audioOutputProvider)
    }

    override fun enableTunnelingV21() {
        normal.enableTunnelingV21()
    }

    override fun disableTunneling() {
        normal.disableTunneling()
    }

    private fun fallbackToNormal(error: Exception) {
        if (handedOffToNormal) return
        handedOffToNormal = true
        val wasDetached = direct.isDeviceLost
        Log.w(TAG, "Direct USB DAC failed (detached=$wasDetached); switching to standard AudioSink", error)
        direct.reset()
        active = normal
        val config = activeConfig ?: return
        runCatching {
            normal.configure(config)
            // If physically unplugged, do not force speaker playback; PlaybackService handles pause_on_disconnect.
            if (playing && !wasDetached) {
                normal.play()
            }
        }.onFailure { normalError ->
            Log.e(TAG, "Fallback configuration of standard AudioSink failed", normalError)
        }
    }

    companion object {
        private const val TAG = "UsbRoutingAudioSink"
    }
}
