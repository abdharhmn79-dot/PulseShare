package com.pulseshare.app.core.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.pulseshare.app.data.model.DevicePeer
import com.pulseshare.app.data.model.PeerTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.NetworkInterface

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

    private val _peers = MutableStateFlow<List<DevicePeer>>(emptyList())
    val peers: StateFlow<List<DevicePeer>> = _peers.asStateFlow()

    fun registerReceiver(deviceName: String, port: Int) {
        unregister()
        val info = NsdServiceInfo().apply {
            serviceName = "$SERVICE_PREFIX${deviceName.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(24)}"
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
        val localIps = getAllLocalIpv4Addresses()

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit

            override fun onServiceFound(service: NsdServiceInfo) {
                if (!service.serviceType.contains("_pulseshare")) return
                if (registeredName != null && service.serviceName == registeredName) return

                runCatching {
                    @Suppress("DEPRECATION")
                    nsdManager.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit

                        override fun onServiceResolved(resolved: NsdServiceInfo) {
                            val host = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                                resolved.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress
                            } else {
                                @Suppress("DEPRECATION")
                                resolved.host?.hostAddress
                            } ?: return

                            if (localIps.contains(host)) return

                            val cleanName = resolved.serviceName.removePrefix(SERVICE_PREFIX).replace('_', ' ')
                            val peer = DevicePeer(
                                id = "lan_$host:${resolved.port}",
                                name = cleanName.ifBlank { host },
                                host = host,
                                port = resolved.port,
                                transport = PeerTransport.LAN_MDNS
                            )
                            val updated = (_peers.value.filterNot { it.id == peer.id } + peer)
                                .sortedBy { it.name.lowercase() }
                            _peers.value = updated
                        }
                    })
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                val cleanName = service.serviceName.removePrefix(SERVICE_PREFIX).replace('_', ' ')
                _peers.value = _peers.value.filterNot { it.name == cleanName }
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

    fun stopDiscovery() {
        discoveryListener?.let { listener ->
            runCatching { nsdManager.stopServiceDiscovery(listener) }
        }
        discoveryListener = null
    }

    fun unregister() {
        registrationListener?.let { listener ->
            runCatching { nsdManager.unregisterService(listener) }
        }
        registrationListener = null
    }

    fun getPrimaryLocalIp(): String {
        return getAllLocalIpv4Addresses().firstOrNull() ?: "127.0.0.1"
    }

    private fun getAllLocalIpv4Addresses(): Set<String> {
        val ips = mutableSetOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptySet()
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        addr.hostAddress?.let { ips.add(it) }
                    }
                }
            }
        }
        return ips
    }
}
