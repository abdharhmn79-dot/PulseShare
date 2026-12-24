package com.pulseshare.app.core.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import com.pulseshare.app.core.net.NetworkUtils
import com.pulseshare.app.data.model.DevicePeer
import com.pulseshare.app.data.model.PeerTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address

/**
 * Local-network mDNS / DNS-SD service discovery using Android's built-in NsdManager.
 * Discovers other PulseShare devices on the same Wi-Fi router or hotspot instantly.
 */
class LanDiscoveryManager(context: Context) {

    companion object {
        const val SERVICE_TYPE = "_pulseshare._tcp."
        const val SERVICE_PREFIX = "PulseShare-"
    }

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var registeredName: String? = null

    // NsdManager can resolve only one service at a time, so found services are queued.
    private val main = Handler(Looper.getMainLooper())
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private val peerIds = mutableMapOf<String, String>()

    // Without this lock many phones silently drop incoming mDNS packets.
    private val multicastLock =
        (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createMulticastLock("pulseshare-mdns").apply { setReferenceCounted(false) }

    private val _peers = MutableStateFlow<List<DevicePeer>>(emptyList())
    val peers: StateFlow<List<DevicePeer>> = _peers.asStateFlow()

    fun registerReceiver(deviceName: String, port: Int) {
        unregister()
        val info = NsdServiceInfo().apply {
            serviceName = "$SERVICE_PREFIX${deviceName.replace(Regex("[^\\p{L}\\p{N}_-]"), "_").take(24)}"
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                registeredName = serviceInfo.serviceName
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                registeredName = null
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
        }
        registrationListener = listener
        runCatching {
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    fun startDiscovery() {
        stopDiscovery()
        _peers.value = emptyList()
        runCatching { multicastLock.acquire() }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit

            override fun onServiceFound(service: NsdServiceInfo) {
                if (!service.serviceType.contains("_pulseshare")) return
                if (service.serviceName == registeredName) return
                main.post {
                    resolveQueue.addLast(service)
                    resolveNext()
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                main.post {
                    val id = peerIds.remove(service.serviceName) ?: return@post
                    _peers.value = _peers.value.filterNot { it.id == id }
                }
            }

            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        }
        discoveryListener = listener
        runCatching {
            nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }
    }

    private fun resolveNext() {
        if (resolving) return
        val service = resolveQueue.removeFirstOrNull() ?: return
        resolving = true
        val done = {
            resolving = false
            resolveNext()
        }
        runCatching {
            @Suppress("DEPRECATION")
            nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    main.post { done() }
                }

                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    main.post {
                        addPeer(resolved)
                        done()
                    }
                }
            })
        }.onFailure { done() }
    }

    private fun addPeer(resolved: NsdServiceInfo) {
        val host = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            resolved.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress
        } else {
            @Suppress("DEPRECATION")
            (resolved.host as? Inet4Address)?.hostAddress
        } ?: return
        if (host in NetworkUtils.localAddresses()) return

        val cleanName = resolved.serviceName.removePrefix(SERVICE_PREFIX).replace('_', ' ')
        val peer = DevicePeer(
            id = "lan_$host:${resolved.port}",
            name = cleanName.ifBlank { host },
            host = host,
            port = resolved.port,
            transport = PeerTransport.LAN_MDNS
        )
        peerIds[resolved.serviceName] = peer.id
        _peers.value = (_peers.value.filterNot { it.id == peer.id } + peer)
            .sortedBy { it.name.lowercase() }
    }

    fun stopDiscovery() {
        discoveryListener?.let { listener ->
            runCatching { nsdManager.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
        resolveQueue.clear()
        runCatching { if (multicastLock.isHeld) multicastLock.release() }
    }

    fun unregister() {
        registrationListener?.let { listener ->
            runCatching { nsdManager.unregisterService(listener) }
        }
        registrationListener = null
    }
}
