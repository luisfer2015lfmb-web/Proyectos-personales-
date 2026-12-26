package com.example.cast

import android.media.MediaCodec
import android.system.ErrnoException
import android.util.Log
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

fun formatCastError(host: String, port: Int, error: Throwable): String {
    Log.e("MirraCastNet", "Fallo conectando a $host:$port", error)
    val errnoInfo = generateSequence<Throwable>(error) { it.cause }
        .filterIsInstance<ErrnoException>()
        .firstOrNull()
        ?.let { " errno=${it.errno}(${it.message})" }
        ?: ""
    val codecInfo = if (error is MediaCodec.CodecException) {
        " codecError=0x${Integer.toHexString(error.errorCode)} recoverable=${error.isRecoverable} transient=${error.isTransient}"
    } else {
        ""
    }
    val causeName = when (error) {
        is MediaCodec.CodecException -> "MediaCodec/Encoder"
        is SocketTimeoutException -> "Timeout"
        is ConnectException -> "Conexión rechazada"
        is NoRouteToHostException -> "Sin ruta hacia el host"
        is UnknownHostException -> "Host no resuelve"
        is SecurityException -> "Bloqueo de permiso/red"
        else -> error::class.java.simpleName
    }
    val detail = error.cause?.message ?: error.message ?: "sin detalle"
    return "Error 0x80001001 ($causeName$errnoInfo$codecInfo) en $host:$port — $detail"
}
