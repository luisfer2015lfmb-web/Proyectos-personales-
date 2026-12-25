package com.example.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared process-wide session state so ScreenSenderService, ScreenReceiverEngine,
 * and the Compose UI always observe real-time streaming status and telemetry.
 */
object CastSessionRepository {
    private val _senderState = MutableStateFlow<SenderState>(SenderState.Idle)
    val senderState: StateFlow<SenderState> = _senderState.asStateFlow()

    private val _receiverState = MutableStateFlow<ReceiverState>(ReceiverState.Stopped)
    val receiverState: StateFlow<ReceiverState> = _receiverState.asStateFlow()

    fun updateSenderState(state: SenderState) {
        _senderState.value = state
    }

    fun updateReceiverState(state: ReceiverState) {
        _receiverState.value = state
    }
}
