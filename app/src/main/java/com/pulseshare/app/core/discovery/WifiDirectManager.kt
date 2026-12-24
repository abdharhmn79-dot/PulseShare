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
import com.pulseshare.app.R
import com.pulseshare.app.data.model.DevicePeer
import com.pulseshare.app.data.model.PeerTransport
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/** Credentials that let a sender join the receiver's group like a normal Wi-Fi network. */
data class P2pGroup(val ssid: String, val passphrase: String)

/**
 * Wi-Fi Direct. The receiver owns the group (so its address is known); the sender joins as client.
 */
class WifiDirectManager(private val context: Context) {

    private val manager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null
    private var receiver: BroadcastReceiver? = null
    private var pendingConnection: CompletableDeferred<WifiP2pInfo>? = null
    private var hosting = false

    private val _peers = MutableStateFlow<List<DevicePeer>>(emptyList())
    val peers: StateFlow<List<DevicePeer>> = _peers.asStateFlow()

    private val _group = MutableStateFlow<P2pGroup?>(null)
    val group: StateFlow<P2pGroup?> = _group.asStateFlow()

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
        }
        val r = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.action) {
                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> requestPeers()
                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> requestConnectionInfo()
                    WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                        val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                        if (state != WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                            _statusMessage.value = context.getString(R.string.wfd_disabled)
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

    private fun action(onDone: (success: Boolean) -> Unit) = object : WifiP2pManager.ActionListener {
        override fun onSuccess() = onDone(true)
        override fun onFailure(reason: Int) = onDone(false)
    }

    /** Receiver side: create a fresh group owned by this device. */
    @SuppressLint("MissingPermission")
    fun startHosting() {
        initialize()
        val mgr = manager ?: return
        val ch = channel ?: return
        hosting = true
        runCatching {
            mgr.removeGroup(ch, action {
                if (!hosting) return@action
                runCatching {
                    mgr.createGroup(ch, action { created ->
                        // Some devices refuse to create a group; stay discoverable instead.
                        if (!created && hosting) startDiscovery()
                    })
                }
            })
        }
    }

    fun stopHosting() {
        if (!hosting) return
        hosting = false
        removeGroup()
    }

    fun removeGroup() {
        _group.value = null
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching { mgr.removeGroup(ch, null) }
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery() {
        initialize()
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching {
            mgr.discoverPeers(ch, action { ok ->
                _statusMessage.value = context.getString(if (ok) R.string.wfd_scanning else R.string.wfd_scan_failed)
                if (ok) requestPeers()
            })
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestPeers() {
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching {
            mgr.requestPeers(ch) { peerList ->
                _peers.value = peerList.deviceList.map { device ->
                    DevicePeer(
                        id = "wfd_${device.deviceAddress}",
                        name = device.deviceName.ifBlank { device.deviceAddress },
                        host = GROUP_OWNER_IP,
                        transport = PeerTransport.WIFI_DIRECT,
                        deviceAddress = device.deviceAddress
                    )
                }
            }
        }
    }

    /**
     * Sender side. `connect()` succeeding only means the invitation was sent, so wait for the
     * connection broadcast. Returns the receiver's address, or a failure with a readable message.
     */
    @SuppressLint("MissingPermission")
    suspend fun connectToPeer(deviceAddress: String): Result<String> {
        initialize()
        val mgr = manager
        val ch = channel
        if (mgr == null || ch == null) return failure(R.string.wfd_unsupported)

        val pending = CompletableDeferred<WifiP2pInfo>()
        pendingConnection = pending
        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
            wps.setup = WpsInfo.PBC
            groupOwnerIntent = 0 // prefer being the client
        }
        runCatching {
            mgr.connect(ch, config, action { ok ->
                if (!ok) pending.completeExceptionally(IllegalStateException())
            })
        }.onFailure { pending.completeExceptionally(it) }

        // The other person has to accept the system dialog, so allow generous time.
        val info = runCatching { withTimeoutOrNull(45_000) { pending.await() } }.getOrNull()
        pendingConnection = null
        val host = info?.groupOwnerAddress?.hostAddress
        return when {
            info == null || host == null -> {
                runCatching { mgr.cancelConnect(ch, null) }
                failure(R.string.wfd_timeout)
            }
            info.isGroupOwner -> {
                removeGroup()
                failure(R.string.wfd_wrong_owner)
            }
            else -> Result.success(host)
        }
    }

    private fun failure(message: Int): Result<String> =
        Result.failure(IllegalStateException(context.getString(message)))

    @SuppressLint("MissingPermission")
    private fun requestConnectionInfo() {
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching {
            mgr.requestConnectionInfo(ch) { info ->
                if (!info.groupFormed) {
                    _group.value = null
                    return@requestConnectionInfo
                }
                pendingConnection?.complete(info)
                if (info.isGroupOwner && hosting) {
                    runCatching {
                        mgr.requestGroupInfo(ch) { g ->
                            if (g != null) _group.value = P2pGroup(g.networkName, g.passphrase.orEmpty())
                        }
                    }
                }
            }
        }
    }

    fun stopAndRelease() {
        hosting = false
        manager?.let { mgr -> channel?.let { ch -> runCatching { mgr.stopPeerDiscovery(ch, null) } } }
        removeGroup()
        receiver?.let { r -> runCatching { context.unregisterReceiver(r) } }
        receiver = null
        channel = null
    }

    companion object {
        const val GROUP_OWNER_IP = "192.168.49.1"
    }
}
