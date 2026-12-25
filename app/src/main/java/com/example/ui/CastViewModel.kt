package com.example.ui

import android.app.Application
import android.content.Intent
import android.view.Surface
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.cast.NetworkUtils
import com.example.cast.NsdDiscoveryManager
import com.example.cast.ScreenReceiverEngine
import com.example.cast.ScreenSenderService
import com.example.data.CastSessionRepository
import com.example.data.CastSettings
import com.example.data.DiscoveredReceiver
import com.example.data.ReceiverState
import com.example.data.RecentTarget
import com.example.data.SenderState
import com.example.data.SettingsRepository
import com.example.data.StreamPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PendingCastTarget(
    val name: String,
    val host: String,
    val port: Int,
    val pin: String,
)

class CastViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepo = SettingsRepository(application)
    private val nsdDiscovery = NsdDiscoveryManager(application)
    private val receiverEngine = ScreenReceiverEngine(application)

    val settings: StateFlow<CastSettings> = settingsRepo.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = CastSettings(),
    )

    val senderState: StateFlow<SenderState> = CastSessionRepository.senderState
    val receiverState: StateFlow<ReceiverState> = CastSessionRepository.receiverState

    val discoveredReceivers: StateFlow<List<DiscoveredReceiver>> = nsdDiscovery.receivers
    val isScanning: StateFlow<Boolean> = nsdDiscovery.isScanning

    private val _localIp = MutableStateFlow(NetworkUtils.getLocalIpv4Address())
    val localIp: StateFlow<String?> = _localIp.asStateFlow()

    private val _isWifiConnected = MutableStateFlow(NetworkUtils.isWifiOrLanConnected(application))
    val isWifiConnected: StateFlow<Boolean> = _isWifiConnected.asStateFlow()

    private var pendingTarget: PendingCastTarget? = null

    fun refreshNetworkInfo() {
        val ctx = getApplication<Application>()
        _localIp.value = NetworkUtils.getLocalIpv4Address()
        _isWifiConnected.value = NetworkUtils.isWifiOrLanConnected(ctx)
    }

    fun startDiscovery() {
        refreshNetworkInfo()
        nsdDiscovery.startDiscovery()
    }

    fun stopDiscovery() {
        nsdDiscovery.stopDiscovery()
    }

    fun prepareCastTarget(name: String, host: String, port: Int, pin: String) {
        pendingTarget = PendingCastTarget(
            name = name.ifBlank { host },
            host = host.trim(),
            port = port,
            pin = pin.trim(),
        )
        CastSessionRepository.updateSenderState(
            SenderState.AwaitingPermission(
                targetName = pendingTarget!!.name,
                host = pendingTarget!!.host,
                port = pendingTarget!!.port,
            )
        )
    }

    fun onMediaProjectionResult(resultCode: Int, data: Intent?) {
        val target = pendingTarget ?: return
        pendingTarget = null
        if (data == null) {
            CastSessionRepository.updateSenderState(
                SenderState.Error(com.example.data.CastError.PERMISSION_DENIED, target.name)
            )
            return
        }

        val cfg = settings.value
        val intent = Intent(getApplication(), ScreenSenderService::class.java).apply {
            action = ScreenSenderService.ACTION_START
            putExtra(ScreenSenderService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenSenderService.EXTRA_PROJECTION_DATA, data)
            putExtra(ScreenSenderService.EXTRA_HOST, target.host)
            putExtra(ScreenSenderService.EXTRA_PORT, target.port)
            putExtra(ScreenSenderService.EXTRA_TARGET_NAME, target.name)
            putExtra(ScreenSenderService.EXTRA_DEVICE_NAME, cfg.deviceName)
            putExtra(ScreenSenderService.EXTRA_PIN, target.pin)
            putExtra(ScreenSenderService.EXTRA_SHORT_EDGE, cfg.preset.shortDimension)
            putExtra(ScreenSenderService.EXTRA_FPS, cfg.fps)
            putExtra(ScreenSenderService.EXTRA_BITRATE_MBPS, cfg.bitrateMbps)
            putExtra(ScreenSenderService.EXTRA_STREAM_AUDIO, cfg.streamAudio)
        }
        ContextCompat.startForegroundService(getApplication(), intent)

        viewModelScope.launch {
            settingsRepo.addRecentTarget(RecentTarget(name = target.name, host = target.host, port = target.port))
        }
    }

    fun cancelPermissionWait() {
        pendingTarget = null
        if (senderState.value is SenderState.AwaitingPermission) {
            CastSessionRepository.updateSenderState(SenderState.Idle)
        }
    }

    fun dismissSenderError() {
        if (senderState.value is SenderState.Error) {
            CastSessionRepository.updateSenderState(SenderState.Idle)
        }
    }

    fun stopSending() {
        pendingTarget = null
        ScreenSenderService.stop(getApplication())
        CastSessionRepository.updateSenderState(SenderState.Idle)
    }

    fun startReceiver() {
        refreshNetworkInfo()
        val cfg = settings.value
        receiverEngine.start(
            port = cfg.port,
            deviceName = cfg.deviceName,
            requiredPin = if (cfg.requirePin) cfg.pin else null,
        )
    }

    fun stopReceiver() {
        receiverEngine.stop()
    }

    fun attachReceiverSurface(surface: Surface?) {
        receiverEngine.attachSurface(surface)
    }

    fun requestReceiverKeyframe() {
        receiverEngine.requestKeyframe()
    }

    fun setReceiverMuted(muted: Boolean) {
        receiverEngine.setMuted(muted)
    }

    fun disconnectReceiverSender() {
        receiverEngine.disconnectCurrentSender()
    }

    fun selectPreset(preset: StreamPreset) {
        viewModelScope.launch {
            settingsRepo.selectPreset(preset)
        }
    }

    fun setStreamAudio(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.setStreamAudio(enabled)
        }
    }

    fun saveSettings(
        deviceName: String,
        preset: StreamPreset,
        fps: Int,
        bitrateMbps: Float,
        streamAudio: Boolean,
        requirePin: Boolean,
        pin: String,
        port: Int,
    ) {
        viewModelScope.launch {
            settingsRepo.updateSettings(
                deviceName = deviceName,
                preset = preset,
                fps = fps,
                bitrateMbps = bitrateMbps,
                streamAudio = streamAudio,
                requirePin = requirePin,
                pin = pin,
                port = port,
            )
        }
    }

    fun regeneratePin(onGenerated: (String) -> Unit) {
        viewModelScope.launch {
            val newPin = settingsRepo.regeneratePin()
            onGenerated(newPin)
        }
    }

    override fun onCleared() {
        nsdDiscovery.release()
        receiverEngine.stop()
        super.onCleared()
    }
}
