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
import android.util.Log
import androidx.core.content.edit
import com.music.app.core.audio.AudioOutputObserver
import dev.usbdac.DacDeviceInfo
import dev.usbdac.DacHotplugEvent
import dev.usbdac.StreamFormat
import dev.usbdac.UsbDac
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/**
 * Coordinates USB DAC discovery, permission requests, safe volume persistence,
 * and status reporting between `dev.usbdac`, [AudioOutputObserver],
 * `PlaybackService`, and `SoundSettingsScreen`.
 *
 * Direct USB output is opt-in and OFF by default; while disabled, this controller
 * never claims any USB device or alters standard Android audio playback.
 */
class UsbDacController(
    private val context: Context,
    private val audioOutputObserver: AudioOutputObserver
) {
    sealed class RouteEvent {
        /** Direct USB became ready (toggle enabled or permission granted); re-route active playback. */
        data object RebindDirectUsb : RouteEvent()

        /** Direct USB was turned off; hand the USB interface back to Android before normal playback. */
        data class HandBackToNormal(val waitForAndroidReclaim: Boolean) : RouteEvent()

        /** Active USB DAC was physically detached; pause playback safely to avoid speaker blasts. */
        data object DeviceDetached : RouteEvent()
    }

    internal interface ActiveVolumeControl {
        val hasHardwareVolume: Boolean
        fun applyFraction(fraction: Float): Double?
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val volumeExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "Music-UsbDac-Vol").apply { isDaemon = true }
    }

    private var hotplugJob: Job? = null
    private var requestedDeviceId: Int? = null
    private val declinedDeviceIds = mutableSetOf<Int>()

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var attachedDevice: DacDeviceInfo? = null

    @Volatile
    private var hasPermission: Boolean = false

    @Volatile
    private var activeVolumeControl: ActiveVolumeControl? = null

    @Volatile
    private var activeStreamDeviceId: Int = -1

    private val _status = MutableStateFlow<UsbDacStatus>(UsbDacStatus.Disabled)
    val status: StateFlow<UsbDacStatus> = _status.asStateFlow()

    private val _dacVolumeLevel = MutableStateFlow(loadSavedVolume())
    val dacVolumeLevel: StateFlow<Float> = _dacVolumeLevel.asStateFlow()

    private val _routeEvents = MutableSharedFlow<RouteEvent>(extraBufferCapacity = 8)
    val routeEvents: SharedFlow<RouteEvent> = _routeEvents.asSharedFlow()

    val isEnabled: Boolean
        get() = enabled

    val isStreamingDirectUsb: Boolean
        get() = _status.value is UsbDacStatus.Active

    /**
     * Fast, non-blocking readiness check safe to invoke from ExoPlayer's playback thread.
     */
    fun isDirectUsbReady(): Boolean {
        return enabled && attachedDevice != null && hasPermission
    }

    fun currentReadyDevice(): DacDeviceInfo? {
        return if (isDirectUsbReady()) attachedDevice else null
    }

    fun start() {
        if (hotplugJob != null) return
        scanAttachedDevices(triggerRebind = false, requestPermissionIfNeeded = enabled)
        hotplugJob = scope.launch {
            runCatching {
                UsbDac.hotplug(appContext).collect { event ->
                    handleHotplugEvent(event)
                }
            }.onFailure { error ->
                Log.w(TAG, "USB DAC hotplug observer stopped", error)
            }
        }
    }

    fun stop() {
        hotplugJob?.cancel()
        hotplugJob = null
        activeVolumeControl = null
        activeStreamDeviceId = -1
        audioOutputObserver.updateExternalBitPerfectState(null)
    }

    /**
     * Enables or disables Direct USB DAC mode (bound to `SoundSettings.bitPerfect`).
     */
    fun setEnabled(newEnabled: Boolean) {
        if (enabled == newEnabled) {
            if (newEnabled) {
                scanAttachedDevices(triggerRebind = false, requestPermissionIfNeeded = true)
            }
            return
        }
        val wasActive = _status.value is UsbDacStatus.Active
        enabled = newEnabled
        if (!newEnabled) {
            requestedDeviceId = null
            activeVolumeControl = null
            activeStreamDeviceId = -1
            audioOutputObserver.updateExternalBitPerfectState(null)
            _status.value = UsbDacStatus.Disabled
            if (wasActive) {
                _routeEvents.tryEmit(RouteEvent.HandBackToNormal(waitForAndroidReclaim = true))
            }
        } else {
            // Re-enabling explicitly clears any prior refusal for the currently attached DAC.
            declinedDeviceIds.clear()
            requestedDeviceId = null
            scanAttachedDevices(triggerRebind = true, requestPermissionIfNeeded = true)
        }
    }

    /**
     * Re-requests USB permission for the currently attached DAC (e.g. from Sound Settings UI).
     */
    fun requestPermissionNow() {
        val device = attachedDevice ?: scanFirstAttachedDac() ?: return
        val deviceId = device.device.deviceId
        declinedDeviceIds.remove(deviceId)
        requestedDeviceId = null
        requestPermissionFor(device, force = true)
    }

    /**
     * Computes an IEM-safe startup volume level for a newly opened USB DAC stream.
     */
    fun resolveStartupVolume(): Float {
        val saved = if (prefs.contains(KEY_VOLUME)) {
            prefs.getFloat(KEY_VOLUME, UsbPcmConverter.DEFAULT_SAFE_VOLUME)
        } else {
            null
        }
        val safe = UsbPcmConverter.safeStartupLevel(saved)
        _dacVolumeLevel.value = safe
        return safe
    }

    /**
     * Adjusts the active USB DAC volume (0f..1f) from the Sound Settings slider or volume keys.
     */
    fun setDacVolume(fraction: Float, persist: Boolean = true) {
        val clamped = fraction.coerceIn(0f, 1f)
        _dacVolumeLevel.value = clamped
        if (persist) {
            prefs.edit { putFloat(KEY_VOLUME, clamped) }
        }
        val current = _status.value
        if (current is UsbDacStatus.Active) {
            _status.value = current.copy(volumeLevel = clamped)
        }
        val control = activeVolumeControl ?: return
        volumeExecutor.execute {
            val appliedDb = runCatching { control.applyFraction(clamped) }
                .onFailure { Log.w(TAG, "Failed to update USB DAC volume", it) }
                .getOrNull()
            if (appliedDb != null) {
                val latest = _status.value
                if (latest is UsbDacStatus.Active) {
                    _status.value = latest.copy(volumeDb = appliedDb)
                }
            }
        }
    }

    /**
     * Steps the active USB DAC volume by [deltaFraction] (e.g., from phone hardware volume keys).
     */
    fun stepVolumeByDelta(deltaFraction: Float) {
        if (!isStreamingDirectUsb || deltaFraction == 0f) return
        setDacVolume((_dacVolumeLevel.value + deltaFraction).coerceIn(0f, 1f), persist = true)
    }

    /**
     * Resets USB DAC volume to the IEM-safe default level (30%), never jumping to 100%.
     */
    fun resetDacVolumeSafely() {
        setDacVolume(UsbPcmConverter.DEFAULT_SAFE_VOLUME, persist = true)
    }

    internal fun attachActiveVolumeControl(control: ActiveVolumeControl) {
        activeVolumeControl = control
    }

    internal fun publishActive(
        deviceId: Int,
        deviceName: String,
        format: StreamFormat,
        isBitPerfectVerified: Boolean,
        hasHardwareVolume: Boolean,
        volumeLevel: Float,
        volumeDb: Double?
    ) {
        activeStreamDeviceId = deviceId
        _dacVolumeLevel.value = volumeLevel.coerceIn(0f, 1f)
        val activeStatus = UsbDacStatus.Active(
            deviceName = deviceName,
            sampleRate = format.sampleRate,
            channelCount = format.channels,
            validBits = format.validBits,
            subslotBytes = format.subslotBytes,
            isBitPerfectVerified = isBitPerfectVerified,
            hasHardwareVolume = hasHardwareVolume,
            volumeLevel = volumeLevel.coerceIn(0f, 1f),
            volumeDb = volumeDb
        )
        _status.value = activeStatus
        audioOutputObserver.updateExternalBitPerfectState(activeStatus.toBitPerfectState())
    }

    internal fun updateActiveMetadata(
        isBitPerfectVerified: Boolean? = null,
        volumeLevel: Float? = null,
        volumeDb: Double? = null
    ) {
        val current = _status.value as? UsbDacStatus.Active ?: return
        val updated = current.copy(
            isBitPerfectVerified = isBitPerfectVerified ?: current.isBitPerfectVerified,
            volumeLevel = volumeLevel?.coerceIn(0f, 1f) ?: current.volumeLevel,
            volumeDb = volumeDb ?: current.volumeDb
        )
        _status.value = updated
        if (volumeLevel != null) {
            _dacVolumeLevel.value = updated.volumeLevel
        }
    }

    internal fun publishInactive(fallbackReason: String? = null) {
        activeVolumeControl = null
        activeStreamDeviceId = -1
        audioOutputObserver.updateExternalBitPerfectState(null)
        if (!enabled) {
            _status.value = UsbDacStatus.Disabled
            return
        }
        val device = attachedDevice
        if (device == null) {
            _status.value = UsbDacStatus.NoDevice
            return
        }
        val name = displayNameFor(device)
        _status.value = when {
            fallbackReason != null -> UsbDacStatus.Fallback(name, fallbackReason)
            !hasPermission -> UsbDacStatus.PermissionRequired(name)
            else -> UsbDacStatus.Ready(name)
        }
    }

    internal fun onDeviceLostDuringPlayback(deviceId: Int) {
        val wasActive = activeStreamDeviceId == deviceId || _status.value is UsbDacStatus.Active
        activeVolumeControl = null
        activeStreamDeviceId = -1
        if (attachedDevice?.device?.deviceId == deviceId) {
            attachedDevice = null
            hasPermission = false
            if (requestedDeviceId == deviceId) requestedDeviceId = null
            declinedDeviceIds.remove(deviceId)
        }
        audioOutputObserver.updateExternalBitPerfectState(null)
        _status.value = if (enabled) UsbDacStatus.NoDevice else UsbDacStatus.Disabled
        if (wasActive) {
            _routeEvents.tryEmit(RouteEvent.DeviceDetached)
        }
    }

    private fun handleHotplugEvent(event: DacHotplugEvent) {
        when (event) {
            is DacHotplugEvent.Attached -> {
                val device = event.device
                attachedDevice = device
                hasPermission = runCatching { UsbDac.hasPermission(appContext, device) }.getOrDefault(false)
                declinedDeviceIds.remove(device.device.deviceId)
                Log.i(TAG, "USB DAC attached: ${displayNameFor(device)}, permission=$hasPermission")
                if (!enabled) return
                if (hasPermission) {
                    _status.value = UsbDacStatus.Ready(displayNameFor(device))
                    _routeEvents.tryEmit(RouteEvent.RebindDirectUsb)
                } else {
                    _status.value = UsbDacStatus.PermissionRequired(displayNameFor(device))
                    requestPermissionFor(device, force = false)
                }
            }

            is DacHotplugEvent.PermissionGranted -> {
                val device = event.device
                attachedDevice = device
                hasPermission = true
                if (requestedDeviceId == device.device.deviceId) requestedDeviceId = null
                declinedDeviceIds.remove(device.device.deviceId)
                Log.i(TAG, "USB DAC permission granted: ${displayNameFor(device)}")
                if (enabled) {
                    _status.value = UsbDacStatus.Ready(displayNameFor(device))
                    _routeEvents.tryEmit(RouteEvent.RebindDirectUsb)
                }
            }

            is DacHotplugEvent.Detached -> {
                val detachedId = event.device.device.deviceId
                Log.i(TAG, "USB DAC detached: ${displayNameFor(event.device)}")
                val wasStreaming = activeStreamDeviceId == detachedId || _status.value is UsbDacStatus.Active
                if (attachedDevice?.device?.deviceId == detachedId) {
                    attachedDevice = null
                    hasPermission = false
                }
                if (requestedDeviceId == detachedId) requestedDeviceId = null
                declinedDeviceIds.remove(detachedId)
                if (wasStreaming) {
                    activeVolumeControl = null
                    activeStreamDeviceId = -1
                    audioOutputObserver.updateExternalBitPerfectState(null)
                    _routeEvents.tryEmit(RouteEvent.DeviceDetached)
                }
                if (enabled) {
                    // Check if another USB DAC remains attached.
                    scanAttachedDevices(triggerRebind = false, requestPermissionIfNeeded = false)
                } else {
                    _status.value = UsbDacStatus.Disabled
                }
            }
        }
    }

    private fun scanAttachedDevices(triggerRebind: Boolean, requestPermissionIfNeeded: Boolean) {
        val device = scanFirstAttachedDac()
        attachedDevice = device
        if (device == null) {
            hasPermission = false
            _status.value = if (enabled) UsbDacStatus.NoDevice else UsbDacStatus.Disabled
            return
        }
        val permitted = runCatching { UsbDac.hasPermission(appContext, device) }.getOrDefault(false)
        hasPermission = permitted
        if (!enabled) {
            _status.value = UsbDacStatus.Disabled
            return
        }
        val name = displayNameFor(device)
        if (permitted) {
            if (_status.value !is UsbDacStatus.Active) {
                _status.value = UsbDacStatus.Ready(name)
            }
            if (triggerRebind) {
                _routeEvents.tryEmit(RouteEvent.RebindDirectUsb)
            }
        } else {
            _status.value = UsbDacStatus.PermissionRequired(name)
            if (requestPermissionIfNeeded) {
                requestPermissionFor(device, force = false)
            }
        }
    }

    private fun scanFirstAttachedDac(): DacDeviceInfo? {
        return runCatching { UsbDac.attachedDacs(appContext).firstOrNull() }
            .onFailure { Log.w(TAG, "Unable to enumerate attached USB DACs", it) }
            .getOrNull()
    }

    private fun requestPermissionFor(device: DacDeviceInfo, force: Boolean) {
        val deviceId = device.device.deviceId
        if (!force && (requestedDeviceId == deviceId || deviceId in declinedDeviceIds)) {
            return
        }
        requestedDeviceId = deviceId
        runCatching {
            UsbDac.requestPermission(appContext, device) { granted ->
                scope.launch {
                    if (requestedDeviceId == deviceId) requestedDeviceId = null
                    if (granted) {
                        declinedDeviceIds.remove(deviceId)
                        if (attachedDevice?.device?.deviceId == deviceId) {
                            hasPermission = true
                            if (enabled) {
                                _status.value = UsbDacStatus.Ready(displayNameFor(device))
                                _routeEvents.tryEmit(RouteEvent.RebindDirectUsb)
                            }
                        }
                    } else {
                        declinedDeviceIds.add(deviceId)
                        if (attachedDevice?.device?.deviceId == deviceId && enabled) {
                            hasPermission = false
                            _status.value = UsbDacStatus.PermissionRequired(displayNameFor(device))
                        }
                    }
                }
            }
        }.onFailure { error ->
            requestedDeviceId = null
            Log.w(TAG, "Failed to request USB DAC permission", error)
        }
    }

    private fun loadSavedVolume(): Float {
        return prefs.getFloat(KEY_VOLUME, UsbPcmConverter.DEFAULT_SAFE_VOLUME).coerceIn(0f, 1f)
    }

    companion object {
        private const val TAG = "UsbDacController"
        private const val PREFS_NAME = "usb_dac_prefs"
        private const val KEY_VOLUME = "dac_volume_fraction"

        fun displayNameFor(device: DacDeviceInfo): String {
            return device.productName.trim().ifEmpty {
                device.manufacturerName.orEmpty().trim().ifEmpty { "USB DAC" }
            }
        }
    }
}
