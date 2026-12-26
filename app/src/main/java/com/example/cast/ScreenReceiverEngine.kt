package com.example.cast

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import com.example.data.CastError
import com.example.data.CastSessionRepository
import com.example.data.ReceiverState
import com.example.data.StreamTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Real-time TCP H.264 + PCM audio screen receiver engine.
 * Accepts one wireless sender at a time, validates optional PIN, decodes H.264 directly
 * onto the provided SurfaceView surface, and plays internal audio via low-latency AudioTrack.
 */
class ScreenReceiverEngine(context: Context) {

    private val appContext = context.applicationContext
    private val nsdManager = NsdDiscoveryManager(appContext)
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var wifiLock: WifiManager.WifiLock? = null
    private var scope: CoroutineScope? = null
    private var serverJob: Job? = null
    private var serverSocket: ServerSocket? = null
    private var clientSocket: Socket? = null
    private var clientOut: DataOutputStream? = null
    private val writeLock = Any()

    @Volatile
    private var targetSurface: Surface? = null

    @Volatile
    private var codec: MediaCodec? = null
    private val codecLock = Any()

    @Volatile
    private var audioTrack: AudioTrack? = null
    private val audioLock = Any()

    private val isMuted = AtomicBoolean(false)
    private val audioActive = AtomicBoolean(false)

    @Volatile
    private var latestConfigPacket: ByteArray? = null

    @Volatile
    private var streamWidth = 720

    @Volatile
    private var streamHeight = 1280

    @Volatile
    private var activeDeviceName = "Android"

    @Volatile
    private var activePin: String? = null

    @Volatile
    private var listeningPort = 51890

    @Volatile
    private var activeSenderName: String = ""

    private val isRunning = AtomicBoolean(false)
    private val framesInWindow = AtomicInteger(0)
    private val bytesInWindow = AtomicLong(0)

    @Volatile
    private var nsdRegistered = false

    @Volatile
    private var nsdErrorCode: Int? = null

    fun setMuted(muted: Boolean) {
        isMuted.set(muted)
    }

    fun start(port: Int, deviceName: String, requiredPin: String?) {
        stop()
        activeDeviceName = deviceName
        activePin = requiredPin?.takeIf { it.length == 4 }
        listeningPort = port
        isRunning.set(true)

        val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = engineScope
        acquireWifiLock()

        serverJob = engineScope.launch {
            var socket: ServerSocket? = null
            try {
                socket = ServerSocket().apply {
                    reuseAddress = true
                    try {
                        bind(InetSocketAddress(port), 8)
                    } catch (bindEx: Exception) {
                        Log.w(TAG, "Port $port busy, falling back to ephemeral port", bindEx)
                        bind(InetSocketAddress(0), 8)
                    }
                }
                serverSocket = socket
                val boundPort = socket.localPort
                listeningPort = boundPort
                val localIp = NetworkUtils.getLocalIpv4Address()
                nsdRegistered = false
                nsdErrorCode = null
                DiagnosticReporter.logEvent("Receiver escuchando en ${localIp ?: "sin-ip"}:$boundPort")

                CastSessionRepository.updateReceiverState(
                    ReceiverState.Listening(
                        localIp = localIp,
                        port = boundPort,
                        deviceName = deviceName,
                        pin = activePin,
                        nsdRegistered = false,
                        nsdErrorCode = null,
                    )
                )

                nsdManager.registerReceiver(
                    displayName = deviceName,
                    port = boundPort,
                    requiresPin = activePin != null,
                    onRegistrationResult = { registered, errorCode ->
                        nsdRegistered = registered
                        nsdErrorCode = errorCode
                        DiagnosticReporter.logEvent(
                            if (registered) "Receiver NSD registrado" else "Receiver NSD error=$errorCode"
                        )
                        if (isRunning.get() && clientSocket == null) {
                            CastSessionRepository.updateReceiverState(
                                ReceiverState.Listening(
                                    localIp = NetworkUtils.getLocalIpv4Address(),
                                    port = boundPort,
                                    deviceName = deviceName,
                                    pin = activePin,
                                    nsdRegistered = registered,
                                    nsdErrorCode = errorCode,
                                )
                            )
                        }
                    },
                )

                while (isActive && isRunning.get()) {
                    val incoming = try {
                        socket.accept()
                    } catch (_: Exception) {
                        if (!isRunning.get()) break else continue
                    }
                    handleClient(incoming)
                    if (isRunning.get()) {
                        CastSessionRepository.updateReceiverState(
                            ReceiverState.Listening(
                                localIp = NetworkUtils.getLocalIpv4Address(),
                                port = boundPort,
                                deviceName = deviceName,
                                pin = activePin,
                                nsdRegistered = nsdRegistered,
                                nsdErrorCode = nsdErrorCode,
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Receiver server error", e)
                DiagnosticReporter.logEvent("Receiver server error: ${e::class.java.simpleName}: ${e.message}")
                if (isRunning.get()) {
                    CastSessionRepository.updateReceiverState(ReceiverState.Error(CastError.PORT_UNAVAILABLE))
                }
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun attachSurface(surface: Surface?) {
        targetSurface = surface
        if (surface != null && surface.isValid && clientSocket != null) {
            reconfigureDecoder(streamWidth, streamHeight, latestConfigPacket)
            requestKeyframe()
        } else {
            releaseDecoder()
        }
    }

    fun requestKeyframe() {
        val out = clientOut ?: return
        scope?.launch(Dispatchers.IO) {
            try {
                synchronized(writeLock) {
                    MirraProtocol.writeEmptyPacket(
                        out,
                        MirraProtocol.PACKET_REQUEST_KEYFRAME,
                        SystemClock.elapsedRealtime(),
                    )
                }
            } catch (_: Exception) {
            }
        }
    }

    fun disconnectCurrentSender() {
        val socket = clientSocket ?: return
        try {
            clientOut?.let { out ->
                synchronized(writeLock) {
                    MirraProtocol.writeEmptyPacket(
                        out,
                        MirraProtocol.PACKET_STOP,
                        SystemClock.elapsedRealtime(),
                    )
                }
            }
        } catch (_: Exception) {
        }
        try {
            socket.close()
        } catch (_: Exception) {
        }
    }

    fun stop() {
        isRunning.set(false)
        nsdManager.unregisterReceiver()
        try {
            clientSocket?.close()
        } catch (_: Exception) {
        }
        clientSocket = null
        clientOut = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        releaseDecoder()
        releaseAudioTrack()
        audioActive.set(false)
        serverJob?.cancel()
        serverJob = null
        scope?.cancel()
        scope = null
        latestConfigPacket = null
        nsdRegistered = false
        nsdErrorCode = null
        releaseWifiLock()
        CastSessionRepository.updateReceiverState(ReceiverState.Stopped)
    }

    @Suppress("DEPRECATION")
    private fun acquireWifiLock() {
        try {
            if (wifiLock == null) {
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wifiManager?.createWifiLock(mode, "mirracast:receiver")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "WifiLock unavailable", e)
        }
    }

    private fun releaseWifiLock() {
        try {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    private fun handleClient(socket: Socket) {
        var input: DataInputStream? = null
        var output: DataOutputStream? = null
        val startTimeMs = SystemClock.elapsedRealtime()
        var lastMetricMs = startTimeMs
        try {
            socket.tcpNoDelay = true
            socket.receiveBufferSize = 512 * 1024
            socket.sendBufferSize = 64 * 1024
            socket.soTimeout = 6000

            input = DataInputStream(BufferedInputStream(socket.getInputStream(), 64 * 1024))
            output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), 8 * 1024))

            val handshake = MirraProtocol.readHandshake(input)
            val expectedPin = activePin
            if (expectedPin != null && handshake.pin != expectedPin) {
                output.writeByte(MirraProtocol.STATUS_BAD_PIN.toInt())
                output.flush()
                return
            }

            output.writeByte(MirraProtocol.STATUS_ACCEPTED.toInt())
            output.flush()

            // Remove short handshake timeout for active streaming (use longer idle timeout)
            socket.soTimeout = 15000

            clientSocket = socket
            clientOut = output
            activeSenderName = handshake.deviceName
            streamWidth = handshake.width
            streamHeight = handshake.height
            latestConfigPacket = null
            audioActive.set(false)
            framesInWindow.set(0)
            bytesInWindow.set(0)

            CastSessionRepository.updateReceiverState(
                ReceiverState.Connected(
                    senderName = activeSenderName,
                    localIp = NetworkUtils.getLocalIpv4Address(),
                    port = listeningPort,
                    videoWidth = streamWidth,
                    videoHeight = streamHeight,
                    audioActive = false,
                )
            )

            // Wait briefly and configure decoder if surface already attached
            if (targetSurface?.isValid == true) {
                reconfigureDecoder(streamWidth, streamHeight, null)
            }

            val bufferInfo = MediaCodec.BufferInfo()
            var reusablePayload = ByteArray(256 * 1024)

            while (isRunning.get() && !socket.isClosed) {
                val header = MirraProtocol.readPacketHeader(input)
                if (header.length > reusablePayload.size) {
                    reusablePayload = ByteArray(header.length)
                }
                if (header.length > 0) {
                    input.readFully(reusablePayload, 0, header.length)
                }

                when (header.type) {
                    MirraProtocol.PACKET_CONFIG -> {
                        val copy = reusablePayload.copyOf(header.length)
                        latestConfigPacket = copy
                        reconfigureDecoder(streamWidth, streamHeight, copy)
                    }

                    MirraProtocol.PACKET_DIMENSIONS -> {
                        if (header.length >= 4) {
                            val bb = ByteBuffer.wrap(reusablePayload, 0, header.length)
                            val newW = bb.short.toInt() and 0xFFFF
                            val newH = bb.short.toInt() and 0xFFFF
                            if (newW in 160..4096 && newH in 160..4096) {
                                streamWidth = newW
                                streamHeight = newH
                                reconfigureDecoder(newW, newH, latestConfigPacket)
                            }
                        }
                    }

                    MirraProtocol.PACKET_KEYFRAME, MirraProtocol.PACKET_FRAME -> {
                        bytesInWindow.addAndGet(header.length.toLong())
                        feedDecoder(
                            data = reusablePayload,
                            length = header.length,
                            ptsUs = header.timestampMs * 1000L,
                            isKeyFrame = header.type == MirraProtocol.PACKET_KEYFRAME,
                            bufferInfo = bufferInfo,
                        )
                    }

                    MirraProtocol.PACKET_PING -> {
                        synchronized(writeLock) {
                            MirraProtocol.writeEmptyPacket(
                                output,
                                MirraProtocol.PACKET_PONG,
                                header.timestampMs,
                            )
                        }
                    }

                    MirraProtocol.PACKET_AUDIO_CONFIG -> {
                        if (header.length >= 5) {
                            val bb = ByteBuffer.wrap(reusablePayload, 0, header.length)
                            val sampleRate = bb.int
                            val channels = bb.get().toInt() and 0xFF
                            configureAudioTrack(sampleRate, channels)
                        }
                    }

                    MirraProtocol.PACKET_AUDIO_DATA -> {
                        bytesInWindow.addAndGet(header.length.toLong())
                        if (!isMuted.get() && header.length > 0) {
                            playAudioFrame(reusablePayload, header.length)
                        }
                    }

                    MirraProtocol.PACKET_STOP -> break
                }

                val now = SystemClock.elapsedRealtime()
                val elapsed = now - lastMetricMs
                if (elapsed >= 500L) {
                    val fps = ((framesInWindow.getAndSet(0) * 1000L) / elapsed).toInt()
                    val bytes = bytesInWindow.getAndSet(0)
                    val mbps = (bytes * 8f) / (elapsed * 1000f)
                    CastSessionRepository.updateReceiverState(
                        ReceiverState.Connected(
                            senderName = activeSenderName,
                            localIp = NetworkUtils.getLocalIpv4Address(),
                            port = listeningPort,
                            videoWidth = streamWidth,
                            videoHeight = streamHeight,
                            audioActive = audioActive.get(),
                            telemetry = StreamTelemetry(
                                fps = fps,
                                bitrateMbps = mbps,
                                width = streamWidth,
                                height = streamHeight,
                                uptimeSeconds = (now - startTimeMs) / 1000L,
                            ),
                        )
                    )
                    lastMetricMs = now
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Client session ended: ${e.message}")
        } finally {
            releaseDecoder()
            releaseAudioTrack()
            audioActive.set(false)
            clientOut = null
            clientSocket = null
            try {
                input?.close()
            } catch (_: Exception) {
            }
            try {
                output?.close()
            } catch (_: Exception) {
            }
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun reconfigureDecoder(width: Int, height: Int, csdData: ByteArray?) {
        val surface = targetSurface ?: return
        if (!surface.isValid) return
        synchronized(codecLock) {
            releaseDecoderLocked()
            try {
                val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
                if (csdData != null && csdData.isNotEmpty()) {
                    format.setByteBuffer("csd-0", ByteBuffer.wrap(csdData))
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    try {
                        format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
                    } catch (_: Exception) {
                    }
                }
                val decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                decoder.configure(format, surface, null, 0)
                decoder.start()
                codec = decoder
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize H.264 decoder", e)
                CastSessionRepository.updateReceiverState(ReceiverState.Error(CastError.DECODER_FAILED))
            }
        }
    }

    private fun feedDecoder(
        data: ByteArray,
        length: Int,
        ptsUs: Long,
        isKeyFrame: Boolean,
        bufferInfo: MediaCodec.BufferInfo,
    ) {
        synchronized(codecLock) {
            val decoder = codec ?: run {
                if (targetSurface?.isValid == true) {
                    reconfigureDecoder(streamWidth, streamHeight, latestConfigPacket)
                }
                codec ?: return
            }
            try {
                val inputIndex = decoder.dequeueInputBuffer(8_000L)
                if (inputIndex >= 0) {
                    val inputBuffer = decoder.getInputBuffer(inputIndex)
                    inputBuffer?.clear()
                    inputBuffer?.put(data, 0, length)
                    val flags = if (isKeyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    decoder.queueInputBuffer(inputIndex, 0, length, ptsUs, flags)
                }

                // Drain immediately with zero artificial buffering for minimal latency
                var outputIndex = decoder.dequeueOutputBuffer(bufferInfo, 0L)
                while (outputIndex >= 0) {
                    decoder.releaseOutputBuffer(outputIndex, true)
                    framesInWindow.incrementAndGet()
                    outputIndex = decoder.dequeueOutputBuffer(bufferInfo, 0L)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Decoder feed error, resetting", e)
                releaseDecoderLocked()
                requestKeyframe()
            }
        }
    }

    private fun releaseDecoder() {
        synchronized(codecLock) {
            releaseDecoderLocked()
        }
    }

    private fun releaseDecoderLocked() {
        val current = codec ?: return
        codec = null
        try {
            current.stop()
        } catch (_: Exception) {
        }
        try {
            current.release()
        } catch (_: Exception) {
        }
    }

    private fun configureAudioTrack(sampleRate: Int, channels: Int) {
        if (sampleRate !in 8000..96000) return
        val channelOut = if (channels == 1) {
            AudioFormat.CHANNEL_OUT_MONO
        } else {
            AudioFormat.CHANNEL_OUT_STEREO
        }
        synchronized(audioLock) {
            releaseAudioTrackLocked()
            try {
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    channelOut,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                if (minBuf <= 0) return

                val builder = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(channelOut)
                            .build(),
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                }

                val track = builder.build()
                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    track.play()
                    audioTrack = track
                    audioActive.set(true)
                } else {
                    track.release()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to initialize AudioTrack", e)
            }
        }
    }

    private fun playAudioFrame(data: ByteArray, length: Int) {
        synchronized(audioLock) {
            val track = audioTrack ?: return
            try {
                track.write(data, 0, length, AudioTrack.WRITE_NON_BLOCKING)
            } catch (_: Exception) {
            }
        }
    }

    private fun releaseAudioTrack() {
        synchronized(audioLock) {
            releaseAudioTrackLocked()
        }
    }

    private fun releaseAudioTrackLocked() {
        val current = audioTrack ?: return
        audioTrack = null
        try {
            current.pause()
            current.flush()
        } catch (_: Exception) {
        }
        try {
            current.release()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val TAG = "MirraReceiver"
    }
}
