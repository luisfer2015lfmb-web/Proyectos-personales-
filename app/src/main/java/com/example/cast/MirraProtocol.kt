package com.example.cast

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/**
 * Compact low-latency framing protocol over TCP (TCP_NODELAY) for real-time H.264 streaming.
 */
object MirraProtocol {
    const val MAGIC: Int = 0x4D524341 // "MRCA"
    const val VERSION: Byte = 0x01
    const val SERVICE_TYPE: String = "_mirracast._tcp."
    const val MAX_PACKET_BYTES: Int = 8 * 1024 * 1024 // 8 MB safety bound

    // Handshake statuses (Receiver -> Sender)
    const val STATUS_ACCEPTED: Byte = 0x01
    const val STATUS_BAD_PIN: Byte = 0x02
    const val STATUS_BUSY: Byte = 0x03
    const val STATUS_REJECTED: Byte = 0x04

    // Stream packet types
    const val PACKET_CONFIG: Byte = 0x01      // H.264 SPS/PPS codec config
    const val PACKET_KEYFRAME: Byte = 0x02    // IDR frame
    const val PACKET_FRAME: Byte = 0x03       // Inter / P frame
    const val PACKET_PING: Byte = 0x04        // Sender -> Receiver RTT ping
    const val PACKET_PONG: Byte = 0x05        // Receiver -> Sender RTT pong
    const val PACKET_DIMENSIONS: Byte = 0x06  // Sender -> Receiver stream size changed
    const val PACKET_STOP: Byte = 0x07        // Graceful close
    const val PACKET_REQUEST_KEYFRAME: Byte = 0x08 // Receiver -> Sender request sync IDR
    const val PACKET_AUDIO_CONFIG: Byte = 0x09 // Sender -> Receiver PCM audio config (sampleRate: Int, channels: Byte)
    const val PACKET_AUDIO_DATA: Byte = 0x0A   // Sender -> Receiver raw 16-bit PCM frame

    const val DEFAULT_AUDIO_SAMPLE_RATE = 48_000
    const val DEFAULT_AUDIO_CHANNELS = 2

    data class HandshakeRequest(
        val deviceName: String,
        val width: Int,
        val height: Int,
        val fps: Int,
        val pin: String,
    )

    data class PacketHeader(
        val type: Byte,
        val timestampMs: Long,
        val length: Int,
    )

    fun writeHandshake(out: DataOutputStream, request: HandshakeRequest) {
        val nameBytes = request.deviceName.take(32).toByteArray(Charsets.UTF_8)
        val pinBytes = request.pin.take(8).toByteArray(Charsets.UTF_8)
        out.writeInt(MAGIC)
        out.writeByte(VERSION.toInt())
        out.writeShort(nameBytes.size)
        out.write(nameBytes)
        out.writeShort(request.width)
        out.writeShort(request.height)
        out.writeByte(request.fps.coerceIn(1, 120))
        out.writeByte(pinBytes.size)
        out.write(pinBytes)
        out.flush()
    }

    fun readHandshake(input: DataInputStream): HandshakeRequest {
        val magic = input.readInt()
        if (magic != MAGIC) throw IOException("Invalid protocol magic")
        val version = input.readByte()
        if (version != VERSION) throw IOException("Unsupported protocol version")
        val nameLen = input.readUnsignedShort()
        if (nameLen > 128) throw IOException("Device name too long")
        val nameBytes = ByteArray(nameLen)
        input.readFully(nameBytes)
        val width = input.readUnsignedShort()
        val height = input.readUnsignedShort()
        val fps = input.readUnsignedByte()
        val pinLen = input.readUnsignedByte()
        if (pinLen > 16) throw IOException("PIN too long")
        val pinBytes = ByteArray(pinLen)
        if (pinLen > 0) input.readFully(pinBytes)
        return HandshakeRequest(
            deviceName = String(nameBytes, Charsets.UTF_8).ifBlank { "Android" },
            width = width.coerceIn(160, 4096),
            height = height.coerceIn(160, 4096),
            fps = fps.coerceIn(1, 120),
            pin = String(pinBytes, Charsets.UTF_8),
        )
    }

    fun writePacket(
        out: DataOutputStream,
        type: Byte,
        timestampMs: Long,
        payload: ByteArray,
        offset: Int = 0,
        length: Int = payload.size,
    ) {
        out.writeByte(type.toInt())
        out.writeLong(timestampMs)
        out.writeInt(length)
        if (length > 0) {
            out.write(payload, offset, length)
        }
        out.flush()
    }

    fun writeEmptyPacket(out: DataOutputStream, type: Byte, timestampMs: Long) {
        out.writeByte(type.toInt())
        out.writeLong(timestampMs)
        out.writeInt(0)
        out.flush()
    }

    fun readPacketHeader(input: DataInputStream): PacketHeader {
        val type = input.readByte()
        val timestampMs = input.readLong()
        val length = input.readInt()
        if (length < 0 || length > MAX_PACKET_BYTES) {
            throw IOException("Invalid packet length: $length")
        }
        return PacketHeader(type = type, timestampMs = timestampMs, length = length)
    }
}
