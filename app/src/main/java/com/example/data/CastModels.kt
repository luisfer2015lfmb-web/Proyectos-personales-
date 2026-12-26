package com.example.data

import androidx.compose.runtime.Immutable

enum class StreamPreset(
    val id: String,
    val shortDimension: Int,
    val defaultFps: Int,
    val defaultBitrateMbps: Float,
) {
    ECO("eco", shortDimension = 480, defaultFps = 24, defaultBitrateMbps = 1.5f),
    SMOOTH("smooth", shortDimension = 540, defaultFps = 30, defaultBitrateMbps = 2.8f),
    BALANCED("balanced", shortDimension = 720, defaultFps = 60, defaultBitrateMbps = 4.5f),
    HD("hd", shortDimension = 1080, defaultFps = 60, defaultBitrateMbps = 8.0f);

    companion object {
        fun fromId(id: String?): StreamPreset = entries.firstOrNull { it.id == id } ?: BALANCED
    }
}

@Immutable
data class DiscoveredReceiver(
    val serviceName: String,
    val displayName: String,
    val host: String,
    val port: Int,
    val requiresPin: Boolean = false,
)

@Immutable
data class RecentTarget(
    val name: String,
    val host: String,
    val port: Int,
)

@Immutable
data class StreamTelemetry(
    val fps: Int = 0,
    val bitrateMbps: Float = 0f,
    val latencyMs: Int = 0,
    val width: Int = 0,
    val height: Int = 0,
    val uptimeSeconds: Long = 0,
)

sealed interface SenderState {
    data object Idle : SenderState
    data class AwaitingPermission(val targetName: String, val host: String, val port: Int) : SenderState
    data class Connecting(val targetName: String, val host: String, val port: Int) : SenderState
    data class Streaming(
        val targetName: String,
        val host: String,
        val port: Int,
        val audioActive: Boolean = false,
        val telemetry: StreamTelemetry = StreamTelemetry(),
    ) : SenderState
    data class Error(
        val errorType: CastError,
        val targetName: String = "",
        val detail: String = "",
    ) : SenderState
}

sealed interface ReceiverState {
    data object Stopped : ReceiverState
    data class Listening(
        val localIp: String?,
        val port: Int,
        val deviceName: String,
        val pin: String?,
        val nsdRegistered: Boolean = false,
        val nsdErrorCode: Int? = null,
    ) : ReceiverState
    data class Connected(
        val senderName: String,
        val localIp: String?,
        val port: Int,
        val videoWidth: Int,
        val videoHeight: Int,
        val videoRotationDegrees: Int = 0,
        val audioActive: Boolean = false,
        val telemetry: StreamTelemetry = StreamTelemetry(),
    ) : ReceiverState
    data class Error(val errorType: CastError) : ReceiverState
}

enum class CastError {
    PERMISSION_DENIED,
    BAD_PIN,
    BUSY,
    REJECTED,
    CONNECT_FAILED,
    STREAM_LOST,
    PORT_UNAVAILABLE,
    DECODER_FAILED,
    ENCODER_FAILED,
}

@Immutable
data class CastSettings(
    val deviceName: String = "Android",
    val preset: StreamPreset = StreamPreset.BALANCED,
    val fps: Int = 60,
    val bitrateMbps: Float = 4.5f,
    val streamAudio: Boolean = true,
    val requirePin: Boolean = false,
    val pin: String = "4821",
    val port: Int = DEFAULT_PORT,
    val recentTargets: List<RecentTarget> = emptyList(),
) {
    companion object {
        const val DEFAULT_PORT = 51890
    }
}
