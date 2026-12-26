package com.example.cast

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import com.example.data.CastError
import com.example.data.CastSessionRepository
import com.example.data.SenderState
import com.example.data.StreamTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Compliant Android 14+ foreground service (mediaProjection) that captures the screen via
 * VirtualDisplay + hardware H.264 MediaCodec and optional internal playback audio (Android 10+),
 * streaming low-latency packets over TCP.
 */
class ScreenSenderService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var streamJob: Job? = null
    private var audioJob: Job? = null
    private var controlReaderJob: Job? = null
    private var pingJob: Job? = null
    private var displayListener: DisplayManager.DisplayListener? = null

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var encoder: MediaCodec? = null
    private var encoderInputSurface: Surface? = null
    private var audioRecord: AudioRecord? = null
    private var socket: Socket? = null
    private var outputStream: DataOutputStream? = null

    private val writeLock = Any()
    private val isStreaming = AtomicBoolean(false)
    private val audioActiveFlag = AtomicBoolean(false)
    private val needsReconfigure = AtomicBoolean(false)
    private val latestRttMs = AtomicInteger(0)
    private val framesSentInWindow = AtomicInteger(0)
    private val bytesSentInWindow = AtomicLong(0)

    @Volatile
    private var targetHost: String = ""

    @Volatile
    private var targetPort: Int = 51890

    @Volatile
    private var targetName: String = ""

    @Volatile
    private var deviceName: String = "Android"

    @Volatile
    private var pin: String = ""

    @Volatile
    private var shortEdge: Int = 720

    @Volatile
    private var targetFps: Int = 60

    @Volatile
    private var targetBitrateBps: Int = 4_500_000

    @Volatile
    private var streamAudioEnabled: Boolean = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCasting()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val projectionData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_PROJECTION_DATA)
                }
                if (resultCode != Activity.RESULT_OK || projectionData == null) {
                    CastSessionRepository.updateSenderState(SenderState.Error(CastError.PERMISSION_DENIED))
                    stopSelf()
                    return START_NOT_STICKY
                }

                targetHost = intent.getStringExtra(EXTRA_HOST).orEmpty()
                targetPort = intent.getIntExtra(EXTRA_PORT, 51890)
                targetName = intent.getStringExtra(EXTRA_TARGET_NAME).orEmpty().ifBlank { targetHost }
                deviceName = intent.getStringExtra(EXTRA_DEVICE_NAME).orEmpty().ifBlank { "Android" }
                pin = intent.getStringExtra(EXTRA_PIN).orEmpty()
                shortEdge = intent.getIntExtra(EXTRA_SHORT_EDGE, 720)
                targetFps = intent.getIntExtra(EXTRA_FPS, 60)
                targetBitrateBps = (intent.getFloatExtra(EXTRA_BITRATE_MBPS, 4.5f) * 1_000_000f).toInt()
                streamAudioEnabled = intent.getBooleanExtra(EXTRA_STREAM_AUDIO, true)

                // Must startForeground with mediaProjection type BEFORE getMediaProjection (API 34+)
                val notification = buildNotification(targetName)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }

                stopCastingResourcesOnly()
                startCasting(resultCode, projectionData)
            }
        }
        return START_NOT_STICKY
    }

    private fun startCasting(resultCode: Int, projectionData: Intent) {
        CastSessionRepository.updateSenderState(
            SenderState.Connecting(targetName = targetName, host = targetHost, port = targetPort)
        )

        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = try {
            projectionManager.getMediaProjection(resultCode, projectionData)
        } catch (e: Exception) {
            Log.e(TAG, "getMediaProjection failed", e)
            CastSessionRepository.updateSenderState(SenderState.Error(CastError.PERMISSION_DENIED, targetName))
            stopSelf()
            return
        }
        if (projection == null) {
            CastSessionRepository.updateSenderState(SenderState.Error(CastError.PERMISSION_DENIED, targetName))
            stopSelf()
            return
        }

        // Required on Android 14+ before createVirtualDisplay
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                if (isStreaming.get()) {
                    stopCasting()
                    stopSelf()
                }
            }
        }, Handler(Looper.getMainLooper()))

        mediaProjection = projection
        isStreaming.set(true)
        registerDisplayListener()

        streamJob = serviceScope.launch {
            runStreamingLoop(projection)
        }
    }

    private suspend fun runStreamingLoop(projection: MediaProjection) {
        val startTimeMs = SystemClock.elapsedRealtime()
        var lastMetricMs = startTimeMs
        var currentSocket: Socket? = null
        try {
            val (rawW, rawH, densityDpi) = getDisplayMetricsInfo()
            val (initialW, initialH) = NetworkUtils.computeAlignedSize(rawW, rawH, shortEdge)
            val localIp = NetworkUtils.getLocalIpv4Address() ?: "sin-ip"
            DiagnosticReporter.logEvent(
                "Sender conectando $localIp -> $targetHost:$targetPort (${initialW}x${initialH}@${targetFps}fps audio=$streamAudioEnabled)"
            )

            currentSocket = Socket().apply {
                tcpNoDelay = true
                sendBufferSize = 512 * 1024
                receiveBufferSize = 64 * 1024
                connect(InetSocketAddress(targetHost, targetPort), 7000)
                soTimeout = 6000
            }
            socket = currentSocket
            DiagnosticReporter.logEvent("TCP conectado a $targetHost:$targetPort")

            val out = DataOutputStream(BufferedOutputStream(currentSocket.getOutputStream(), 128 * 1024))
            val input = DataInputStream(BufferedInputStream(currentSocket.getInputStream(), 8 * 1024))
            outputStream = out

            MirraProtocol.writeHandshake(
                out,
                MirraProtocol.HandshakeRequest(
                    deviceName = deviceName,
                    width = initialW,
                    height = initialH,
                    fps = targetFps,
                    pin = pin,
                ),
            )

            val status = input.readByte()
            if (status != MirraProtocol.STATUS_ACCEPTED) {
                val err = when (status) {
                    MirraProtocol.STATUS_BAD_PIN -> CastError.BAD_PIN
                    MirraProtocol.STATUS_BUSY -> CastError.BUSY
                    else -> CastError.REJECTED
                }
                DiagnosticReporter.logEvent("Handshake rechazado status=$status en $targetHost:$targetPort")
                CastSessionRepository.updateSenderState(SenderState.Error(err, targetName))
                stopCasting()
                stopSelf()
                return
            }
            DiagnosticReporter.logEvent("Handshake aceptado por $targetHost:$targetPort")

            currentSocket.soTimeout = 0 // non-blocking reader waits for PONG/control frames
            startControlReader(input)
            startPingLoop(out)
            startAudioCaptureIfAvailable(projection, out)

            var encW = initialW
            var encH = initialH
            setupEncoderAndVirtualDisplay(projection, encW, encH, densityDpi)

            CastSessionRepository.updateSenderState(
                SenderState.Streaming(
                    targetName = targetName,
                    host = targetHost,
                    port = targetPort,
                    audioActive = audioActiveFlag.get(),
                    telemetry = StreamTelemetry(width = encW, height = encH),
                )
            )

            val bufferInfo = MediaCodec.BufferInfo()
            var reusableBytes = ByteArray(256 * 1024)
            var lastConfigBytes: ByteArray? = null

            while (serviceScope.isActive && isStreaming.get()) {
                if (needsReconfigure.compareAndSet(true, false)) {
                    val (nwRaw, nhRaw, nDpi) = getDisplayMetricsInfo()
                    val (nw, nh) = NetworkUtils.computeAlignedSize(nwRaw, nhRaw, shortEdge)
                    if (nw != encW || nh != encH) {
                        encW = nw
                        encH = nh
                        releaseEncoderAndVirtualDisplay()
                        val dimPayload = ByteBuffer.allocate(4)
                            .putShort(encW.toShort())
                            .putShort(encH.toShort())
                            .array()
                        synchronized(writeLock) {
                            MirraProtocol.writePacket(
                                out,
                                MirraProtocol.PACKET_DIMENSIONS,
                                SystemClock.elapsedRealtime(),
                                dimPayload,
                            )
                        }
                        setupEncoderAndVirtualDisplay(projection, encW, encH, nDpi)
                    }
                }

                val activeEncoder = encoder ?: break
                val index = activeEncoder.dequeueOutputBuffer(bufferInfo, 5_000L)
                if (index >= 0) {
                    val encodedBuffer = activeEncoder.getOutputBuffer(index)
                    if (encodedBuffer != null && bufferInfo.size > 0) {
                        if (bufferInfo.size > reusableBytes.size) {
                            reusableBytes = ByteArray(bufferInfo.size)
                        }
                        encodedBuffer.position(bufferInfo.offset)
                        encodedBuffer.limit(bufferInfo.offset + bufferInfo.size)
                        encodedBuffer.get(reusableBytes, 0, bufferInfo.size)

                        val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        val isKeyFrame = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
                        val nowMs = SystemClock.elapsedRealtime()

                        if (isConfig) {
                            lastConfigBytes = reusableBytes.copyOf(bufferInfo.size)
                            synchronized(writeLock) {
                                MirraProtocol.writePacket(
                                    out,
                                    MirraProtocol.PACKET_CONFIG,
                                    nowMs,
                                    reusableBytes,
                                    0,
                                    bufferInfo.size,
                                )
                            }
                        } else {
                            // Re-send SPS/PPS right before IDR if available for instant receiver recovery
                            val cfg = lastConfigBytes
                            if (isKeyFrame && cfg != null) {
                                synchronized(writeLock) {
                                    MirraProtocol.writePacket(out, MirraProtocol.PACKET_CONFIG, nowMs, cfg)
                                }
                            }
                            val type = if (isKeyFrame) MirraProtocol.PACKET_KEYFRAME else MirraProtocol.PACKET_FRAME
                            synchronized(writeLock) {
                                MirraProtocol.writePacket(out, type, nowMs, reusableBytes, 0, bufferInfo.size)
                            }
                            framesSentInWindow.incrementAndGet()
                            bytesSentInWindow.addAndGet(bufferInfo.size.toLong())
                        }
                    }
                    activeEncoder.releaseOutputBuffer(index, false)
                }

                val now = SystemClock.elapsedRealtime()
                val elapsed = now - lastMetricMs
                if (elapsed >= 500L) {
                    val fps = ((framesSentInWindow.getAndSet(0) * 1000L) / elapsed).toInt()
                    val bytes = bytesSentInWindow.getAndSet(0)
                    val mbps = (bytes * 8f) / (elapsed * 1000f)
                    CastSessionRepository.updateSenderState(
                        SenderState.Streaming(
                            targetName = targetName,
                            host = targetHost,
                            port = targetPort,
                            audioActive = audioActiveFlag.get(),
                            telemetry = StreamTelemetry(
                                fps = fps,
                                bitrateMbps = mbps,
                                latencyMs = latestRttMs.get(),
                                width = encW,
                                height = encH,
                                uptimeSeconds = (now - startTimeMs) / 1000L,
                            ),
                        )
                    )
                    lastMetricMs = now
                }
            }
        } catch (e: Exception) {
            val formatted = formatCastError(targetHost, targetPort, e)
            DiagnosticReporter.logEvent(formatted)
            DiagnosticReporter.captureAndSave(
                context = applicationContext,
                appVersion = BuildConfig.VERSION_NAME,
                role = "Emisor",
                targetInfo = "$targetHost:$targetPort",
                lastError = formatted,
            )
            if (isStreaming.get()) {
                val err = when {
                    e is MediaCodec.CodecException -> CastError.ENCODER_FAILED
                    CastSessionRepository.senderState.value is SenderState.Connecting -> CastError.CONNECT_FAILED
                    else -> CastError.STREAM_LOST
                }
                CastSessionRepository.updateSenderState(SenderState.Error(err, targetName, formatted))
            }
        } finally {
            try {
                currentSocket?.close()
            } catch (_: Exception) {
            }
            stopCastingResourcesOnly()
            stopSelf()
        }
    }

    private fun setupEncoderAndVirtualDisplay(
        projection: MediaProjection,
        width: Int,
        height: Int,
        densityDpi: Int,
    ) {
        val attempts: List<Pair<String, () -> MediaCodec>> = listOf(
            "HW-LowLatency" to {
                val format = buildVideoFormat(
                    width = width,
                    height = height,
                    includeLowLatencyHints = true,
                    includeProfile = true,
                )
                MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                    configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                }
            },
            "HW-Compatible" to {
                val format = buildVideoFormat(
                    width = width,
                    height = height,
                    includeLowLatencyHints = false,
                    includeProfile = false,
                )
                MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
                    configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                }
            },
            "SW-Fallback" to {
                val swName = findSoftwareAvcEncoderName()
                    ?: throw IllegalStateException("No software AVC encoder available")
                val format = buildVideoFormat(
                    width = width,
                    height = height,
                    includeLowLatencyHints = false,
                    includeProfile = false,
                )
                MediaCodec.createByCodecName(swName).apply {
                    configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                }
            },
        )

        var lastError: Throwable? = null
        for ((label, createAndConfigure) in attempts) {
            var candidateCodec: MediaCodec? = null
            var candidateSurface: Surface? = null
            try {
                val c = createAndConfigure()
                candidateCodec = c
                val s = c.createInputSurface()
                candidateSurface = s
                c.start()

                val vd = projection.createVirtualDisplay(
                    "MirraCastDisplay",
                    width,
                    height,
                    densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    s,
                    null,
                    null,
                )
                encoder = c
                encoderInputSurface = s
                virtualDisplay = vd
                DiagnosticReporter.logEvent("Encoder iniciado ($label) ${width}x${height}@${targetFps}fps")
                return
            } catch (e: Exception) {
                lastError = e
                DiagnosticReporter.logEvent(
                    "Encoder $label falló (${e::class.java.simpleName}: ${e.message})"
                )
                try {
                    candidateCodec?.stop()
                } catch (_: Exception) {
                }
                try {
                    candidateCodec?.release()
                } catch (_: Exception) {
                }
                try {
                    candidateSurface?.release()
                } catch (_: Exception) {
                }
            }
        }
        throw lastError ?: IllegalStateException("Unable to start H.264 encoder")
    }

    private fun buildVideoFormat(
        width: Int,
        height: Int,
        includeLowLatencyHints: Boolean,
        includeProfile: Boolean,
    ): MediaFormat {
        return MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, targetBitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            if (includeLowLatencyHints) {
                setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 50_000L)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setInteger(MediaFormat.KEY_LATENCY, 0)
                }
            }
            if (includeProfile) {
                setInteger(
                    MediaFormat.KEY_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline,
                )
            }
        }
    }

    private fun findSoftwareAvcEncoderName(): String? {
        return try {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            list.codecInfos.firstOrNull { info ->
                if (!info.isEncoder) return@firstOrNull false
                val supportsAvc = info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }
                if (!supportsAvc) return@firstOrNull false
                val name = info.name.lowercase()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.isSoftwareOnly
                } else {
                    name.startsWith("omx.google.") || name.startsWith("c2.android.")
                }
            }?.name
        } catch (_: Exception) {
            null
        }
    }

    private fun startControlReader(input: DataInputStream) {
        controlReaderJob = serviceScope.launch(Dispatchers.IO) {
            try {
                while (isActive && isStreaming.get()) {
                    val header = MirraProtocol.readPacketHeader(input)
                    if (header.length > 0) {
                        input.skipBytes(header.length)
                    }
                    when (header.type) {
                        MirraProtocol.PACKET_PONG -> {
                            val rtt = (SystemClock.elapsedRealtime() - header.timestampMs).toInt()
                            if (rtt in 0..9999) latestRttMs.set(rtt)
                        }
                        MirraProtocol.PACKET_REQUEST_KEYFRAME -> {
                            requestSyncFrame()
                        }
                        MirraProtocol.PACKET_STOP -> {
                            stopCasting()
                            stopSelf()
                            break
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun startPingLoop(out: DataOutputStream) {
        pingJob = serviceScope.launch(Dispatchers.IO) {
            while (isActive && isStreaming.get()) {
                delay(1500L)
                try {
                    synchronized(writeLock) {
                        MirraProtocol.writeEmptyPacket(
                            out,
                            MirraProtocol.PACKET_PING,
                            SystemClock.elapsedRealtime(),
                        )
                    }
                } catch (_: Exception) {
                    break
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudioCaptureIfAvailable(projection: MediaProjection, out: DataOutputStream) {
        audioActiveFlag.set(false)
        if (!streamAudioEnabled) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "RECORD_AUDIO not granted; continuing with video only")
            return
        }

        val sampleRate = MirraProtocol.DEFAULT_AUDIO_SAMPLE_RATE
        val channels = MirraProtocol.DEFAULT_AUDIO_CHANNELS
        val channelMask = AudioFormat.CHANNEL_IN_STEREO
        val encoding = AudioFormat.ENCODING_PCM_16BIT

        val minBufSize = AudioRecord.getMinBufferSize(sampleRate, channelMask, encoding)
        if (minBufSize <= 0) return

        // 20ms stereo PCM16 frame = 48000 * 2 * 2 * 0.02 = 3840 bytes
        val chunkBytes = 3840
        val record = try {
            val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val audioFormat = AudioFormat.Builder()
                .setEncoding(encoding)
                .setSampleRate(sampleRate)
                .setChannelMask(channelMask)
                .build()
            AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(captureConfig)
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(maxOf(minBufSize, chunkBytes * 2))
                .build()
        } catch (e: Exception) {
            Log.w(TAG, "AudioPlaybackCapture init failed", e)
            return
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return
        }

        audioRecord = record
        audioActiveFlag.set(true)

        audioJob = serviceScope.launch(Dispatchers.IO) {
            try {
                val cfgPayload = ByteBuffer.allocate(5)
                    .putInt(sampleRate)
                    .put(channels.toByte())
                    .array()
                synchronized(writeLock) {
                    MirraProtocol.writePacket(
                        out,
                        MirraProtocol.PACKET_AUDIO_CONFIG,
                        SystemClock.elapsedRealtime(),
                        cfgPayload,
                    )
                }

                record.startRecording()
                val buffer = ByteArray(chunkBytes)
                while (isActive && isStreaming.get()) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        synchronized(writeLock) {
                            MirraProtocol.writePacket(
                                out,
                                MirraProtocol.PACKET_AUDIO_DATA,
                                SystemClock.elapsedRealtime(),
                                buffer,
                                0,
                                read,
                            )
                        }
                        bytesSentInWindow.addAndGet(read.toLong())
                    } else if (read < 0) {
                        break
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Audio capture stopped", e)
            } finally {
                audioActiveFlag.set(false)
                releaseAudioRecord()
            }
        }
    }

    private fun requestSyncFrame() {
        try {
            val params = Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            }
            encoder?.setParameters(params)
        } catch (_: Exception) {
        }
    }

    private fun registerDisplayListener() {
        val dm = getSystemService(DisplayManager::class.java) ?: return
        var lastRotation = dm.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        val listener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId != Display.DEFAULT_DISPLAY) return
                val current = dm.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
                if (current != lastRotation) {
                    lastRotation = current
                    needsReconfigure.set(true)
                }
            }
        }
        displayListener = listener
        dm.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
    }

    private fun getDisplayMetricsInfo(): Triple<Int, Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val densityDpi = resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            Triple(bounds.width(), bounds.height(), densityDpi)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        }
    }

    private fun stopCasting() {
        val wasStreaming = isStreaming.getAndSet(false)
        try {
            outputStream?.let { out ->
                synchronized(writeLock) {
                    MirraProtocol.writeEmptyPacket(out, MirraProtocol.PACKET_STOP, SystemClock.elapsedRealtime())
                }
            }
        } catch (_: Exception) {
        }
        stopCastingResourcesOnly()
        if (wasStreaming && CastSessionRepository.senderState.value !is SenderState.Error) {
            CastSessionRepository.updateSenderState(SenderState.Idle)
        }
    }

    private fun stopCastingResourcesOnly() {
        isStreaming.set(false)
        displayListener?.let { listener ->
            try {
                getSystemService(DisplayManager::class.java)?.unregisterDisplayListener(listener)
            } catch (_: Exception) {
            }
        }
        displayListener = null
        audioActiveFlag.set(false)
        audioJob?.cancel()
        audioJob = null
        releaseAudioRecord()
        pingJob?.cancel()
        pingJob = null
        controlReaderJob?.cancel()
        controlReaderJob = null
        streamJob?.cancel()
        streamJob = null
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
        outputStream = null
        releaseEncoderAndVirtualDisplay()
        try {
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null
    }

    private fun releaseAudioRecord() {
        val current = audioRecord ?: return
        audioRecord = null
        try {
            if (current.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                current.stop()
            }
        } catch (_: Exception) {
        }
        try {
            current.release()
        } catch (_: Exception) {
        }
    }

    private fun releaseEncoderAndVirtualDisplay() {
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        virtualDisplay = null
        try {
            encoder?.stop()
        } catch (_: Exception) {
        }
        try {
            encoder?.release()
        } catch (_: Exception) {
        }
        encoder = null
        try {
            encoderInputSurface?.release()
        } catch (_: Exception) {
        }
        encoderInputSurface = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(destination: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = Intent(this, ScreenSenderService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notif_sending_title))
            .setContentText(getString(R.string.notif_sending_text, destination))
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.notif_stop_action),
                stopPending,
            )
            .build()
    }

    override fun onDestroy() {
        stopCasting()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "MirraSender"
        private const val CHANNEL_ID = "mirracast_stream"
        private const val NOTIFICATION_ID = 4201

        const val ACTION_START = "com.example.cast.ACTION_START"
        const val ACTION_STOP = "com.example.cast.ACTION_STOP"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_PROJECTION_DATA = "projection_data"
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_TARGET_NAME = "target_name"
        const val EXTRA_DEVICE_NAME = "device_name"
        const val EXTRA_PIN = "pin"
        const val EXTRA_SHORT_EDGE = "short_edge"
        const val EXTRA_FPS = "fps"
        const val EXTRA_BITRATE_MBPS = "bitrate_mbps"
        const val EXTRA_STREAM_AUDIO = "stream_audio"

        fun stop(context: Context) {
            val stopIntent = Intent(context, ScreenSenderService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(stopIntent)
        }
    }
}
