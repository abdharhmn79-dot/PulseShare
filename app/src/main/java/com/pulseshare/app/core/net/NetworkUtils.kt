package com.pulseshare.app.core.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

object NetworkUtils {

    /** Private IPv4 addresses of this device, best candidate first. Cellular and VPN are excluded. */
    fun localAddresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .mapNotNull { iface -> AddressRules.interfaceRank(iface.name)?.let { it to iface } }
            .sortedBy { it.first }
            .flatMap { (_, iface) -> iface.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .mapNotNull { it.hostAddress }
            .filter { AddressRules.isPrivateIpv4(it) }
            .distinct()
    }.getOrDefault(emptyList())

    /**
     * The Wi-Fi network whose subnet contains [host]. Android sends traffic over mobile data when
     * Wi-Fi has no internet (hotspot, offline router), so sockets must be bound to this network.
     */
    @Suppress("DEPRECATION")
    fun networkFor(context: Context, host: String): Network? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val target = InetAddress.getByName(host).address
        cm.allNetworks.firstOrNull { network ->
            val caps = cm.getNetworkCapabilities(network)
            caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                cm.getLinkProperties(network)?.linkAddresses.orEmpty().any {
                    AddressRules.samePrefix(it.address.address, target, it.prefixLength)
                }
        }
    }.getOrNull()

    fun openSocket(context: Context, host: String, port: Int, network: Network?, timeoutMs: Int): Socket {
        val socket = Socket()
        try {
            (network ?: networkFor(context, host))?.bindSocket(socket)
            socket.connect(InetSocketAddress(host, port), timeoutMs)
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
        return socket
    }

    /** Returns the first of [hosts] that accepts a TCP connection, or null. */
    suspend fun findReachable(
        context: Context,
        hosts: List<String>,
        port: Int,
        network: Network? = null,
        attempts: Int = 1
    ): String? = withContext(Dispatchers.IO) {
        repeat(attempts) { attempt ->
            for (host in hosts) {
                val ok = runCatching { openSocket(context, host, port, network, 2_000).close() }.isSuccess
                if (ok) return@withContext host
            }
            if (attempt < attempts - 1) delay(1_000)
        }
        null
    }
}
