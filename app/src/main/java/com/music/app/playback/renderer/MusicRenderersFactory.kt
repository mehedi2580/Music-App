/*
 * Copyright (c) 2026 Christians Martínez Alvarado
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

package com.music.app.playback.renderer

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.music.app.playback.processor.BalanceAudioProcessor
import com.music.app.playback.processor.ReplayGainAudioProcessor
import com.music.app.playback.usbdac.UsbDacController
import com.music.app.playback.usbdac.UsbDirectAudioSink
import com.music.app.playback.usbdac.UsbDirectRoutingAudioSink

@OptIn(UnstableApi::class)
class MusicRenderersFactory(
    context: Context,
    private val balanceProcessor: BalanceAudioProcessor,
    private val replayGainProcessor: ReplayGainAudioProcessor,
    private val usbDacController: UsbDacController
) : DefaultRenderersFactory(context) {

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean
    ): AudioSink {
        val normalSink = DefaultAudioSink.Builder(context)
            .setAudioProcessors(arrayOf(balanceProcessor, replayGainProcessor))
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .build()
        val directUsbSink = UsbDirectAudioSink(context, usbDacController)
        return UsbDirectRoutingAudioSink(
            normal = normalSink,
            direct = directUsbSink,
            controller = usbDacController
        )
    }
}