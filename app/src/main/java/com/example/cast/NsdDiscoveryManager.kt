package com.example.cast

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.example.data.DiscoveredReceiver
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.ArrayDeque

/**
 * Wraps Android NsdManager (mDNS) for advertising this device as a MirraCast receiver
 * and discovering nearby receivers on the same Wi-Fi network.
 * Uses registerServiceInfoCallback on API 34+ with queued resolveService fallback on API < 34.
 */
class NsdDiscoveryManager(context: Context) {

    private val appContext = context.applicationContext
    private val nsdManager: NsdManager? =
        appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager: WifiManager? =
        appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private var multicastLock: WifiManager.MulticastLock? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    private var isResolving = false
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private val serviceInfoCallbacks = mutableMapOf<String, NsdManager.ServiceInfoCallback>()
    private var localServiceName: String? = null

    private val _receivers = MutableStateFlow<List<DiscoveredReceiver>>(emptyList())
    val receivers: StateFlow<List<DiscoveredReceiver>> = _receivers.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    fun registerReceiver(
        displayName: String,
        port: Int,
        requiresPin: Boolean,
        onRegistrationResult: ((registered: Boolean, errorCode: Int?) -> Unit)? = null,
    ) {
        unregisterReceiver()
        val manager = nsdManager ?: run {
            onRegistrationResult?.invoke(false, -1)
            return
        }
        acquireMulticastLock()

        val safeName = displayName.trim().ifBlank { "Android" }.take(24)
        val info = NsdServiceInfo().apply {
            serviceName = "MirraCast-$safeName"
            serviceType = MirraProtocol.SERVICE_TYPE
            setPort(port)
            setAttribute("name", safeName)
            setAttribute("pin", if (requiresPin) "1" else "0")
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                localServiceName = serviceInfo.serviceName
                Log.d(TAG, "Registered NSD service: ${serviceInfo.serviceName}")
                onRegistrationResult?.invoke(true, null)
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD registration failed: $errorCode")
                onRegistrationResult?.invoke(false, errorCode)
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                localServiceName = null
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                Log.w(TAG, "NSD unregistration failed: $errorCode")
            }
        }
        registrationListener = listener
        try {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to register NSD service", e)
            onRegistrationResult?.invoke(false, -2)
        }
    }

    fun unregisterReceiver() {
        val listener = registrationListener ?: return
        registrationListener = null
        try {
            nsdManager?.unregisterService(listener)
        } catch (_: Exception) {
        }
        localServiceName = null
        releaseMulticastLockIfUnused()
    }

    fun startDiscovery() {
        stopDiscovery()
        val manager = nsdManager ?: return
        acquireMulticastLock()
        _receivers.value = emptyList()
        _isScanning.value = true

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _isScanning.value = true
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (!service.serviceType.contains("_mirracast")) return
                if (localServiceName != null && service.serviceName == localServiceName) return
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    registerServiceInfoCallbackApi34(manager, service)
                } else {
                    enqueueResolve(service)
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    unregisterServiceInfoCallbackApi34(manager, service.serviceName)
                }
                removeReceiver(service.serviceName)
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _isScanning.value = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isScanning.value = false
                Log.w(TAG, "NSD discovery start failed: $errorCode")
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _isScanning.value = false
            }
        }
        discoveryListener = listener
        try {
            manager.discoverServices(MirraProtocol.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            _isScanning.value = false
            Log.w(TAG, "Unable to start NSD discovery", e)
        }
    }

    fun stopDiscovery() {
        val listener = discoveryListener
        discoveryListener = null
        _isScanning.value = false
        synchronized(resolveQueue) {
            resolveQueue.clear()
            isResolving = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val manager = nsdManager
            val callbacksToRemove = synchronized(serviceInfoCallbacks) {
                val copy = serviceInfoCallbacks.values.toList()
                serviceInfoCallbacks.clear()
                copy
            }
            if (manager != null) {
                callbacksToRemove.forEach { callback ->
                    try {
                        manager.unregisterServiceInfoCallback(callback)
                    } catch (_: Exception) {
                    }
                }
            }
        }
        if (listener != null) {
            try {
                nsdManager?.stopServiceDiscovery(listener)
            } catch (_: Exception) {
            }
        }
        releaseMulticastLockIfUnused()
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun registerServiceInfoCallbackApi34(manager: NsdManager, service: NsdServiceInfo) {
        val serviceName = service.serviceName
        val shouldRegister = synchronized(serviceInfoCallbacks) {
            !serviceInfoCallbacks.containsKey(serviceName)
        }
        if (!shouldRegister) return

        val callback = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                Log.w(TAG, "ServiceInfoCallback registration failed for $serviceName: $errorCode; falling back to resolveService")
                synchronized(serviceInfoCallbacks) {
                    serviceInfoCallbacks.remove(serviceName)
                }
                enqueueResolve(service)
            }

            override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                handleResolved(serviceInfo)
            }

            override fun onServiceLost() {
                synchronized(serviceInfoCallbacks) {
                    serviceInfoCallbacks.remove(serviceName)
                }
                removeReceiver(serviceName)
            }

            override fun onServiceInfoCallbackUnregistered() {
                synchronized(serviceInfoCallbacks) {
                    serviceInfoCallbacks.remove(serviceName)
                }
            }
        }

        synchronized(serviceInfoCallbacks) {
            serviceInfoCallbacks[serviceName] = callback
        }
        try {
            manager.registerServiceInfoCallback(
                service,
                ContextCompat.getMainExecutor(appContext),
                callback,
            )
        } catch (e: Exception) {
            synchronized(serviceInfoCallbacks) {
                serviceInfoCallbacks.remove(serviceName)
            }
            Log.w(TAG, "registerServiceInfoCallback exception for $serviceName", e)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun unregisterServiceInfoCallbackApi34(manager: NsdManager, serviceName: String) {
        val callback = synchronized(serviceInfoCallbacks) {
            serviceInfoCallbacks.remove(serviceName)
        } ?: return
        try {
            manager.unregisterServiceInfoCallback(callback)
        } catch (_: Exception) {
        }
    }

    private fun enqueueResolve(serviceInfo: NsdServiceInfo) {
        synchronized(resolveQueue) {
            if (resolveQueue.any { it.serviceName == serviceInfo.serviceName }) return
            resolveQueue.add(serviceInfo)
            if (isResolving) return
            isResolving = true
        }
        resolveNext()
    }

    @Suppress("DEPRECATION")
    private fun resolveNext() {
        val next = synchronized(resolveQueue) {
            if (resolveQueue.isEmpty()) {
                isResolving = false
                return
            }
            resolveQueue.removeFirst()
        }
        val manager = nsdManager ?: run {
            synchronized(resolveQueue) { isResolving = false }
            return
        }

        try {
            manager.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Log.d(TAG, "Resolve failed for ${serviceInfo.serviceName}: $errorCode")
                    resolveNext()
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    handleResolved(serviceInfo)
                    resolveNext()
                }
            })
        } catch (e: Exception) {
            Log.w(TAG, "resolveService exception", e)
            resolveNext()
        }
    }

    @Suppress("DEPRECATION")
    private fun handleResolved(serviceInfo: NsdServiceInfo) {
        val hostAddress = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            serviceInfo.hostAddresses.firstOrNull { addr ->
                addr is java.net.Inet4Address && !addr.isLoopbackAddress
            }?.hostAddress ?: serviceInfo.hostAddresses.firstOrNull()?.hostAddress
        } else {
            serviceInfo.host?.hostAddress
        } ?: return

        val myIp = NetworkUtils.getLocalIpv4Address()
        if (myIp != null && hostAddress == myIp) return

        val attrs = serviceInfo.attributes
        val displayName = attrs?.get("name")?.let { String(it, Charsets.UTF_8) }
            ?.takeIf { it.isNotBlank() }
            ?: serviceInfo.serviceName.removePrefix("MirraCast-").ifBlank { hostAddress }
        val requiresPin = attrs?.get("pin")?.let { String(it, Charsets.UTF_8) } == "1"

        val resolved = DiscoveredReceiver(
            serviceName = serviceInfo.serviceName,
            displayName = displayName,
            host = hostAddress,
            port = serviceInfo.port,
            requiresPin = requiresPin,
        )

        val updated = (_receivers.value.filterNot {
            it.serviceName == resolved.serviceName || (it.host == resolved.host && it.port == resolved.port)
        } + resolved).sortedBy { it.displayName.lowercase() }
        _receivers.value = updated
    }

    private fun removeReceiver(serviceName: String) {
        _receivers.value = _receivers.value.filterNot { it.serviceName == serviceName }
    }

    private fun acquireMulticastLock() {
        try {
            if (multicastLock == null) {
                multicastLock = wifiManager?.createMulticastLock("mirracast_nsd")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (multicastLock?.isHeld == false) {
                multicastLock?.acquire()
            }
        } catch (e: Exception) {
            Log.w(TAG, "MulticastLock unavailable", e)
        }
    }

    private fun releaseMulticastLockIfUnused() {
        if (registrationListener != null || discoveryListener != null) return
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        } catch (_: Exception) {
        }
    }

    fun release() {
        stopDiscovery()
        unregisterReceiver()
    }

    companion object {
        private const val TAG = "MirraNsd"
    }
}
