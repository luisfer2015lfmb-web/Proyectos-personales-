package com.example.data

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.random.Random

private val Context.mirraDataStore: DataStore<Preferences> by preferencesDataStore(name = "mirracast_prefs")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val PRESET = stringPreferencesKey("stream_preset")
        val FPS = intPreferencesKey("stream_fps")
        val BITRATE_MBPS = floatPreferencesKey("stream_bitrate_mbps")
        val STREAM_AUDIO = booleanPreferencesKey("stream_audio")
        val REQUIRE_PIN = booleanPreferencesKey("require_pin")
        val PIN = stringPreferencesKey("receiver_pin")
        val PORT = intPreferencesKey("receiver_port")
        val RECENT_TARGETS = stringPreferencesKey("recent_targets")
    }

    private val defaultDeviceName: String = buildDefaultDeviceName()

    val settingsFlow: Flow<CastSettings> = context.mirraDataStore.data.map { prefs ->
        CastSettings(
            deviceName = prefs[Keys.DEVICE_NAME]?.takeIf { it.isNotBlank() } ?: defaultDeviceName,
            preset = StreamPreset.fromId(prefs[Keys.PRESET]),
            fps = prefs[Keys.FPS]?.coerceIn(15, 60) ?: StreamPreset.BALANCED.defaultFps,
            bitrateMbps = prefs[Keys.BITRATE_MBPS]?.coerceIn(1.0f, 12.0f) ?: StreamPreset.BALANCED.defaultBitrateMbps,
            streamAudio = prefs[Keys.STREAM_AUDIO] ?: true,
            requirePin = prefs[Keys.REQUIRE_PIN] ?: false,
            pin = prefs[Keys.PIN]?.takeIf { it.length == 4 } ?: "4821",
            port = prefs[Keys.PORT]?.takeIf { it in 1024..65535 } ?: CastSettings.DEFAULT_PORT,
            recentTargets = decodeRecentTargets(prefs[Keys.RECENT_TARGETS].orEmpty()),
        )
    }

    suspend fun updateSettings(
        deviceName: String,
        preset: StreamPreset,
        fps: Int,
        bitrateMbps: Float,
        streamAudio: Boolean,
        requirePin: Boolean,
        pin: String,
        port: Int,
    ) {
        context.mirraDataStore.edit { prefs ->
            prefs[Keys.DEVICE_NAME] = deviceName.trim().ifBlank { defaultDeviceName }.take(28)
            prefs[Keys.PRESET] = preset.id
            prefs[Keys.FPS] = fps.coerceIn(15, 60)
            prefs[Keys.BITRATE_MBPS] = bitrateMbps.coerceIn(1.0f, 12.0f)
            prefs[Keys.STREAM_AUDIO] = streamAudio
            prefs[Keys.REQUIRE_PIN] = requirePin
            prefs[Keys.PIN] = pin.filter { it.isDigit() }.padStart(4, '0').take(4)
            prefs[Keys.PORT] = port.coerceIn(1024, 65535)
        }
    }

    suspend fun setStreamAudio(enabled: Boolean) {
        context.mirraDataStore.edit { prefs ->
            prefs[Keys.STREAM_AUDIO] = enabled
        }
    }

    suspend fun selectPreset(preset: StreamPreset) {
        context.mirraDataStore.edit { prefs ->
            prefs[Keys.PRESET] = preset.id
            prefs[Keys.FPS] = preset.defaultFps
            prefs[Keys.BITRATE_MBPS] = preset.defaultBitrateMbps
        }
    }

    suspend fun addRecentTarget(target: RecentTarget) {
        context.mirraDataStore.edit { prefs ->
            val current = decodeRecentTargets(prefs[Keys.RECENT_TARGETS].orEmpty())
            val updated = (listOf(target) + current.filterNot { it.host == target.host && it.port == target.port })
                .take(4)
            prefs[Keys.RECENT_TARGETS] = encodeRecentTargets(updated)
        }
    }

    suspend fun regeneratePin(): String {
        val newPin = Random.nextInt(1000, 10000).toString()
        context.mirraDataStore.edit { prefs ->
            prefs[Keys.PIN] = newPin
        }
        return newPin
    }

    private fun buildDefaultDeviceName(): String {
        val model = Build.MODEL?.trim().orEmpty()
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        return when {
            model.isBlank() -> "Android"
            manufacturer.isNotBlank() && !model.startsWith(manufacturer, ignoreCase = true) ->
                "${manufacturer.replaceFirstChar { it.uppercase() }} $model".take(24)
            else -> model.take(24)
        }
    }

    private fun encodeRecentTargets(targets: List<RecentTarget>): String =
        targets.joinToString(separator = "\n") {
            val safeName = it.name.replace("|", " ").replace("\n", " ").take(28)
            "$safeName|${it.host}|${it.port}"
        }

    private fun decodeRecentTargets(raw: String): List<RecentTarget> =
        raw.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split("|")
                if (parts.size != 3) return@mapNotNull null
                val port = parts[2].toIntOrNull() ?: return@mapNotNull null
                if (parts[1].isBlank() || port !in 1024..65535) return@mapNotNull null
                RecentTarget(name = parts[0].ifBlank { parts[1] }, host = parts[1], port = port)
            }
            .toList()
}
