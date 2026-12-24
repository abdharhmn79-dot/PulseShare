package com.pulseshare.app.core.discovery

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import com.pulseshare.app.data.model.DevicePeer
import com.pulseshare.app.data.model.PeerTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android Wi-Fi Direct (P2P) manager for true offline device-to-device discovery
 * and direct group negotiation with no router or mobile data required.
 */
class WifiDirectManager(private val context: Context) {

    private val manager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null
    private var receiver: BroadcastReceiver? = null

    private val _peers = MutableStateFlow<List<DevicePeer>>(emptyList())
    val peers: StateFlow<List<DevicePeer>> = _peers.asStateFlow()

    private val _groupOwnerIp = MutableStateFlow<String?>(null)
    val groupOwnerIp: StateFlow<String?> = _groupOwnerIp.asStateFlow()

    private val _isGroupOwner = MutableStateFlow(false)
    val isGroupOwner: StateFlow<Boolean> = _isGroupOwner.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    fun initialize() {
        if (manager == null || channel != null) return
        channel = manager.initialize(context, context.mainLooper, null)
        registerReceiver()
    }

    private fun registerReceiver() {
        if (receiver != null) return
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }
        val r = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> requestPeers()
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> requestConnectionInfo()
                    WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                        val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                        if (state != WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                            _statusMessage.value = "Wi-Fi Direct disabled — enable Wi-Fi"
                        }
                    }
                }
            }
        }
        receiver = r
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            context.registerReceiver(r, filter)
        }
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(defaultPort: Int = DevicePeer.DEFAULT_TRANSFER_PORT) {
        initialize()
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching {
            mgr.discoverPeers(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _statusMessage.value = "Wi-Fi Direct scanning active"
                    requestPeers(defaultPort)
                }

                override fun onFailure(reason: Int) {
                    _statusMessage.value = "Wi-Fi Direct scan unavailable (code $reason)"
                }
            })
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestPeers(defaultPort: Int = DevicePeer.DEFAULT_TRANSFER_PORT) {
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching {
            mgr.requestPeers(ch) { peerList ->
                _peers.value = peerList.deviceList.map { device ->
                    DevicePeer(
                        id = "wfd_${device.deviceAddress}",
                        name = device.deviceName.ifBlank { device.deviceAddress },
                        host = _groupOwnerIp.value ?: "192.168.49.1",
                        port = defaultPort,
                        transport = PeerTransport.WIFI_DIRECT,
                        deviceAddress = device.deviceAddress
                    )
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun connectToPeer(
        deviceAddress: String,
        onConnected: (groupOwnerHost: String) -> Unit,
        onError: (String) -> Unit
    ) {
        initialize()
        val mgr = manager ?: run {
            onError("Wi-Fi Direct not supported on this device")
            return
        }
        val ch = channel ?: run {
            onError("Wi-Fi Direct channel not ready")
            return
        }
        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
            wps.setup = WpsInfo.PBC
        }
        runCatching {
            mgr.connect(ch, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _statusMessage.value = "Connecting via Wi-Fi Direct…"
                    requestConnectionInfo { info ->
                        val host = info.groupOwnerAddress?.hostAddress
                        if (!host.isNullOrBlank()) {
                            onConnected(host)
                        }
                    }
                }

                override fun onFailure(reason: Int) {
                    onError("Wi-Fi Direct connection failed (code $reason)")
                }
            })
        }.onFailure { onError(it.message ?: "Wi-Fi Direct error") }
    }

    private fun requestConnectionInfo(callback: ((WifiP2pInfo) -> Unit)? = null) {
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching {
            mgr.requestConnectionInfo(ch) { info ->
                if (info.groupFormed) {
                    _isGroupOwner.value = info.isGroupOwner
                    _groupOwnerIp.value = info.groupOwnerAddress?.hostAddress
                    callback?.invoke(info)
                }
            }
        }
    }

    fun stopAndRelease() {
        val mgr = manager
        val ch = channel
        if (mgr != null && ch != null) {
            runCatching { mgr.stopPeerDiscovery(ch, null) }
            runCatching { mgr.removeGroup(ch, null) }
        }
        receiver?.let { r -> runCatching { context.unregisterReceiver(r) } }
        receiver = null
        channel = null
    }
}
