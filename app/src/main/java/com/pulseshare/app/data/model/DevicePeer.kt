package com.pulseshare.app.data.model

enum class PeerTransport {
    WIFI_DIRECT,
    LAN_MDNS,
    HOTSPOT,
    MANUAL_IP
}

data class DevicePeer(
    val id: String,
    val name: String,
    val host: String,
    val port: Int = DEFAULT_TRANSFER_PORT,
    val transport: PeerTransport,
    val deviceAddress: String? = null,
    val signalHint: String? = null
) {
    companion object {
        const val DEFAULT_TRANSFER_PORT = 45880
        const val DEFAULT_WEBSHARE_PORT = 8080
    }
}
