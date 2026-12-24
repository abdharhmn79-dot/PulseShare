package com.pulseshare.app.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.pulseshare.app.R
import com.pulseshare.app.core.crypto.TransferCrypto
import com.pulseshare.app.core.discovery.HotspotInfo
import com.pulseshare.app.core.discovery.LanDiscoveryManager
import com.pulseshare.app.core.discovery.LocalHotspotManager
import com.pulseshare.app.core.discovery.WifiDirectManager
import com.pulseshare.app.core.net.AddressRules
import com.pulseshare.app.core.net.NetworkUtils
import com.pulseshare.app.core.net.WifiJoiner
import com.pulseshare.app.core.protocol.CompletedTransferRecord
import com.pulseshare.app.core.protocol.FileTransferEngine
import com.pulseshare.app.core.qr.QrCodeGenerator
import com.pulseshare.app.core.service.TransferForegroundService
import com.pulseshare.app.core.webshare.WebShareServer
import com.pulseshare.app.data.db.AppDatabase
import com.pulseshare.app.data.db.TransferEntity
import com.pulseshare.app.data.model.ActiveTransfer
import com.pulseshare.app.data.model.AppSettings
import com.pulseshare.app.data.model.DevicePeer
import com.pulseshare.app.data.model.FileCategory
import com.pulseshare.app.data.model.ShareableFile
import com.pulseshare.app.data.model.TransferDirection
import com.pulseshare.app.data.model.TransferStatus
import com.pulseshare.app.data.prefs.SettingsRepository
import com.pulseshare.app.data.repo.DeviceMediaRepository
import com.pulseshare.app.data.repo.TransferHistoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val ctx = application.applicationContext
    private val settingsRepo = SettingsRepository(ctx)
    private val mediaRepo = DeviceMediaRepository(ctx)
    private val historyRepo = TransferHistoryRepository(AppDatabase.getInstance(ctx).transferDao())

    private val lanDiscovery = LanDiscoveryManager(ctx)
    private val wifiDirect = WifiDirectManager(ctx)
    private val hotspotManager = LocalHotspotManager(ctx)
    private val wifiJoiner = WifiJoiner(ctx)

    private val _activeTransfers = MutableStateFlow<List<ActiveTransfer>>(emptyList())
    val activeTransfers: StateFlow<List<ActiveTransfer>> = _activeTransfers.asStateFlow()

    private val transferEngine = FileTransferEngine(
        context = ctx,
        onProgress = { progress -> handleProgress(progress) },
        onCompleted = { record -> handleCompleted(record) }
    )

    private val _webShareLogs = MutableStateFlow<List<String>>(emptyList())
    val webShareLogs: StateFlow<List<String>> = _webShareLogs.asStateFlow()

    private val webShareServer = WebShareServer(
        context = ctx,
        transferEngine = transferEngine,
        onLog = { line ->
            _webShareLogs.update { (listOf(line) + it).take(30) }
        },
        onFileUploaded = { fileName, sizeBytes, savedUri ->
            handleCompleted(
                CompletedTransferRecord(
                    id = UUID.randomUUID().toString(),
                    fileName = fileName,
                    mimeType = "application/octet-stream",
                    fileSize = sizeBytes,
                    direction = TransferDirection.RECEIVED,
                    status = TransferStatus.COMPLETED,
                    peerName = "WebShare Browser",
                    localUri = savedUri,
                    sha256 = null,
                    sha256Verified = false,
                    encrypted = false,
                    durationMs = 1L
                )
            )
        }
    )

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val history: StateFlow<List<TransferEntity>> = historyRepo.allTransfers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val totalSentBytes: StateFlow<Long> = historyRepo.totalSentBytes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val totalReceivedBytes: StateFlow<Long> = historyRepo.totalReceivedBytes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0L)

    val discoveredPeers: StateFlow<List<DevicePeer>> = combine(
        lanDiscovery.peers,
        wifiDirect.peers
    ) { lan, wfd ->
        (lan + wfd).distinctBy { it.id }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hotspotInfo: StateFlow<HotspotInfo?> = hotspotManager.hotspotInfo
    val hotspotError: StateFlow<String?> = hotspotManager.error
    val wifiDirectStatus: StateFlow<String?> = wifiDirect.statusMessage

    private val _selectedCategory = MutableStateFlow(FileCategory.PHOTO)
    val selectedCategory: StateFlow<FileCategory> = _selectedCategory.asStateFlow()

    private val _categoryFiles = MutableStateFlow<List<ShareableFile>>(emptyList())
    val categoryFiles: StateFlow<List<ShareableFile>> = _categoryFiles.asStateFlow()

    private val _selectedFiles = MutableStateFlow<List<ShareableFile>>(emptyList())
    val selectedFiles: StateFlow<List<ShareableFile>> = _selectedFiles.asStateFlow()

    private val _webShareFiles = MutableStateFlow<List<ShareableFile>>(emptyList())
    val webShareFiles: StateFlow<List<ShareableFile>> = _webShareFiles.asStateFlow()

    private val _pairingPin = MutableStateFlow(TransferCrypto.generatePairingPin())
    val pairingPin: StateFlow<String> = _pairingPin.asStateFlow()

    private val _isReceiving = MutableStateFlow(false)
    val isReceiving: StateFlow<Boolean> = _isReceiving.asStateFlow()

    private val _isWebShareRunning = MutableStateFlow(false)
    val isWebShareRunning: StateFlow<Boolean> = _isWebShareRunning.asStateFlow()

    private val _localIp = MutableStateFlow(primaryIp())
    val localIp: StateFlow<String> = _localIp.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _receiveQrBitmap = MutableStateFlow<Bitmap?>(null)
    val receiveQrBitmap: StateFlow<Bitmap?> = _receiveQrBitmap.asStateFlow()

    private val _webShareQrBitmap = MutableStateFlow<Bitmap?>(null)
    val webShareQrBitmap: StateFlow<Bitmap?> = _webShareQrBitmap.asStateFlow()

    private var sendJob: Job? = null
    private var loadJob: Job? = null
    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    init {
        loadCategory(FileCategory.PHOTO)
        // Addresses and credentials arrive asynchronously; keep the UI and QR codes current.
        viewModelScope.launch { settings.collect { refreshQrCodes() } }
        viewModelScope.launch { hotspotManager.hotspotInfo.collect { refreshLocalIp() } }
        viewModelScope.launch { wifiDirect.group.collect { refreshLocalIp() } }
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    private fun primaryIp(): String = NetworkUtils.localAddresses().firstOrNull() ?: "127.0.0.1"

    fun refreshLocalIp() {
        _localIp.value = hotspotInfo.value?.gatewayIp?.takeIf { it.isNotBlank() } ?: primaryIp()
        refreshQrCodes()
    }

    fun regeneratePin() {
        _pairingPin.value = TransferCrypto.generatePairingPin()
        refreshQrCodes()
        if (_isReceiving.value) {
            stopReceiving()
            startReceiving()
        }
        if (_isWebShareRunning.value) {
            stopWebShare()
            startWebShare()
        }
    }

    private fun refreshQrCodes() {
        val ip = _localIp.value
        val s = settings.value
        val pin = _pairingPin.value
        val hs = hotspotInfo.value
        val p2p = wifiDirect.group.value
        val receivePayload = QrCodeGenerator.buildPairingPayload(
            hosts = (listOf(ip) + NetworkUtils.localAddresses()).distinct().filter { it != "127.0.0.1" }.take(4),
            port = s.transferPort,
            pin = pin,
            deviceName = s.deviceName,
            ssid = hs?.ssid ?: p2p?.ssid,
            password = hs?.password ?: p2p?.passphrase
        )
        val webUrl = "http://$ip:${s.webSharePort}/?pin=$pin"
        viewModelScope.launch(Dispatchers.Default) {
            _receiveQrBitmap.value = QrCodeGenerator.generateBitmap(receivePayload)
            _webShareQrBitmap.value = QrCodeGenerator.generateBitmap(webUrl)
        }
    }

    // ---- File picker ----

    fun loadCategory(category: FileCategory) {
        _selectedCategory.value = category
        loadJob?.cancel()
        _categoryFiles.value = emptyList()
        _isLoading.value = true
        loadJob = viewModelScope.launch {
            _categoryFiles.value = mediaRepo.loadCategory(category)
            _isLoading.value = false
        }
    }

    fun toggleFileSelection(file: ShareableFile) {
        _selectedFiles.update { current ->
            if (current.any { it.id == file.id }) current.filterNot { it.id == file.id }
            else current + file
        }
    }

    fun selectAll(files: List<ShareableFile>) {
        _selectedFiles.update { current ->
            val ids = files.mapTo(HashSet()) { it.id }
            if (current.mapTo(HashSet()) { it.id }.containsAll(ids)) current.filterNot { it.id in ids }
            else (current + files).distinctBy { it.id }
        }
    }

    /** Parses the receiver's pairing QR code, joins its Wi-Fi if needed, and sends. */
    fun sendFromQr(content: String) {
        val qr = runCatching { org.json.JSONObject(content) }.getOrNull()
        val array = qr?.optJSONArray("hosts")
        val hosts = (List(array?.length() ?: 0) { array!!.optString(it) } + qr?.optString("host").orEmpty())
            .filter { AddressRules.isPrivateIpv4(it) }
            .distinct()
        val port = qr?.optInt("port") ?: 0
        val pin = qr?.optString("pin").orEmpty()
        val ssid = qr?.optString("ssid").orEmpty()
        val pass = qr?.optString("pass").orEmpty()
        if (qr?.optString("app") != "PulseShare" || port !in 1024..65535 || (hosts.isEmpty() && ssid.isBlank())) {
            _statusBanner.value = ctx.getString(R.string.qr_invalid)
            return
        }
        val name = qr.optString("name")
        launchSendJob(port, name.ifBlank { hosts.firstOrNull() ?: ssid }, pin) {
            NetworkUtils.findReachable(ctx, hosts, port)?.let { return@launchSendJob Target(it) }
            if (ssid.isNotBlank()) {
                _statusBanner.value = ctx.getString(R.string.joining_wifi, ssid)
                val network = wifiJoiner.join(ssid, pass)
                if (network != null) {
                    val candidates = (hosts + WifiDirectManager.GROUP_OWNER_IP).distinct()
                    NetworkUtils.findReachable(ctx, candidates, port, network, attempts = 3)
                        ?.let { return@launchSendJob Target(it, network) }
                } else {
                    error(ctx.getString(R.string.qr_wifi_hint, ssid, pass))
                }
            }
            error(ctx.getString(R.string.err_unreachable))
        }
    }

    fun addUrisToSendSelection(uris: List<Uri>) {
        viewModelScope.launch(Dispatchers.IO) {
            val resolved = uris.mapNotNull { mediaRepo.resolveUri(it) }
            if (resolved.isNotEmpty()) {
                _selectedFiles.update { (it + resolved).distinctBy { f -> f.uri.toString() } }
            }
        }
    }

    fun addUrisToWebShare(uris: List<Uri>) {
        viewModelScope.launch(Dispatchers.IO) {
            val resolved = uris.mapNotNull { mediaRepo.resolveUri(it) }
            if (resolved.isNotEmpty()) {
                _webShareFiles.update { (it + resolved).distinctBy { f -> f.uri.toString() } }
            }
        }
    }

    fun removeWebShareFile(fileId: String) {
        _webShareFiles.update { list -> list.filterNot { it.id == fileId } }
    }

    fun clearSelectedFiles() {
        _selectedFiles.value = emptyList()
    }

    // ---- Discovery ----

    fun startDiscovery() {
        refreshLocalIp()
        lanDiscovery.startDiscovery()
        wifiDirect.startDiscovery()
    }

    fun stopDiscovery() {
        lanDiscovery.stopDiscovery()
    }

    // ---- Receiving ----

    fun startReceiving() {
        refreshLocalIp()
        val s = settings.value
        val pin = _pairingPin.value
        _isReceiving.value = true
        lanDiscovery.registerReceiver(s.deviceName, s.transferPort)
        if (hotspotInfo.value == null) wifiDirect.startHosting()
        transferEngine.startServer(
            scope = viewModelScope,
            port = s.transferPort,
            pairingPin = pin,
            verifySha256 = s.verifySha256,
            onError = { err ->
                _statusBanner.value = err
                _isReceiving.value = false
            }
        )
        TransferForegroundService.update(
            ctx,
            ctx.getString(R.string.notif_receiving_title),
            "${_localIp.value}:${s.transferPort} • PIN $pin"
        )
    }

    fun stopReceiving() {
        _isReceiving.value = false
        transferEngine.stopServer()
        lanDiscovery.unregister()
        // Leaving the screen must not tear down the link under a file that is still arriving.
        val receivingNow = _activeTransfers.value.any {
            it.direction == TransferDirection.RECEIVED &&
                (it.status == TransferStatus.IN_PROGRESS || it.status == TransferStatus.VERIFYING)
        }
        if (!receivingNow) wifiDirect.stopHosting()
        if (!_isWebShareRunning.value) {
            TransferForegroundService.stop(ctx)
        }
    }

    fun toggleHotspot() {
        if (hotspotInfo.value != null) {
            hotspotManager.stopHotspot()
            if (_isReceiving.value) wifiDirect.startHosting()
        } else {
            wifiDirect.stopHosting() // many radios cannot run both at once
            hotspotManager.startHotspot()
        }
    }

    // ---- Sending ----

    private class Target(val host: String, val network: android.net.Network? = null)

    fun sendToPeer(peer: DevicePeer, pin: String) {
        val address = peer.deviceAddress
        launchSendJob(peer.port, peer.name, pin) {
            if (peer.transport == com.pulseshare.app.data.model.PeerTransport.WIFI_DIRECT && address != null) {
                val host = wifiDirect.connectToPeer(address).getOrThrow()
                // DHCP on the new link can lag behind the connection event.
                NetworkUtils.findReachable(ctx, listOf(host), peer.port, attempts = 5)
                    ?.let { Target(it) } ?: error(ctx.getString(R.string.err_unreachable))
            } else {
                NetworkUtils.findReachable(ctx, listOf(peer.host), peer.port, attempts = 2)
                    ?.let { Target(it) } ?: error(ctx.getString(R.string.err_unreachable))
            }
        }
    }

    fun sendToManualIp(host: String, pin: String) {
        val cleanHost = host.trim()
        if (cleanHost.isBlank()) {
            _statusBanner.value = ctx.getString(R.string.err_enter_ip)
            return
        }
        val port = settings.value.transferPort
        launchSendJob(port, cleanHost, pin) {
            NetworkUtils.findReachable(ctx, listOf(cleanHost), port, attempts = 2)
                ?.let { Target(it) } ?: error(ctx.getString(R.string.err_unreachable))
        }
    }

    private fun launchSendJob(
        port: Int,
        peerName: String,
        pin: String,
        connect: suspend () -> Target
    ) {
        val files = _selectedFiles.value
        val cleanPin = pin.trim()
        if (files.isEmpty()) {
            _statusBanner.value = ctx.getString(R.string.err_select_files)
            return
        }
        if (cleanPin.length != 6) {
            _statusBanner.value = ctx.getString(R.string.err_enter_pin)
            return
        }
        // Ignore double taps instead of cancelling a transfer that is already running.
        if (sendJob?.isActive == true) {
            _statusBanner.value = ctx.getString(R.string.err_send_busy)
            return
        }
        val s = settings.value
        TransferForegroundService.update(ctx, ctx.getString(R.string.app_name), ctx.getString(R.string.connecting_to, peerName), 0)
        sendJob = viewModelScope.launch {
            try {
                val target = connect()
                transferEngine.sendFiles(
                    host = target.host,
                    port = port,
                    peerName = peerName,
                    senderName = s.deviceName,
                    pairingPin = cleanPin,
                    files = files,
                    encrypted = s.encryptionEnabled,
                    verifySha256 = s.verifySha256,
                    chunkSizeKb = s.chunkSizeKb,
                    network = target.network
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _statusBanner.value = e.message ?: ctx.getString(R.string.err_unreachable)
            } finally {
                wifiJoiner.release()
                if (!_isReceiving.value) wifiDirect.removeGroup()
                if (!_isReceiving.value && !_isWebShareRunning.value) {
                    TransferForegroundService.stop(ctx)
                }
            }
        }
    }

    fun cancelTransfers() {
        sendJob?.cancel()
        transferEngine.cancelTransfers()
        // Files still waiting in the queue never start, so close them out here.
        _activeTransfers.update { list ->
            list.map { if (it.isRunning) it.copy(status = TransferStatus.CANCELLED) else it }
        }
        if (!_isReceiving.value && !_isWebShareRunning.value) TransferForegroundService.stop(ctx)
    }

    fun clearFinishedTransfers() {
        _activeTransfers.update { list -> list.filter { it.isRunning } }
    }

    // ---- WebShare ----

    fun startWebShare() {
        refreshLocalIp()
        val s = settings.value
        val pin = _pairingPin.value
        _isWebShareRunning.value = true
        val url = "http://${_localIp.value}:${s.webSharePort}"
        webShareServer.start(
            scope = viewModelScope,
            port = s.webSharePort,
            pin = pin,
            filesProvider = { _webShareFiles.value.ifEmpty { _selectedFiles.value } },
            onError = { err ->
                _statusBanner.value = err
                _isWebShareRunning.value = false
            }
        )
        TransferForegroundService.update(
            ctx,
            ctx.getString(R.string.webshare_title),
            "$url • PIN $pin"
        )
    }

    fun stopWebShare() {
        _isWebShareRunning.value = false
        webShareServer.stop()
        if (!_isReceiving.value) {
            TransferForegroundService.stop(ctx)
        }
    }

    // ---- Progress & History ----

    private fun handleProgress(progress: ActiveTransfer) {
        _activeTransfers.update { list ->
            val filtered = list.filterNot { it.id == progress.id }
            (listOf(progress) + filtered).take(100)
        }
        if (progress.status == TransferStatus.IN_PROGRESS) {
            val pct = (progress.progress * 100).toInt().coerceIn(0, 100)
            val title = if (progress.direction == TransferDirection.SENT) {
                ctx.getString(R.string.notif_transfer_sending, progress.fileName)
            } else {
                ctx.getString(R.string.notif_transfer_receiving, progress.fileName)
            }
            TransferForegroundService.update(ctx, title, "$pct% • ${progress.peerName}", pct)
        }
    }

    private fun handleCompleted(record: CompletedTransferRecord) {
        viewModelScope.launch(Dispatchers.IO) {
            historyRepo.record(
                TransferEntity(
                    id = record.id,
                    fileName = record.fileName,
                    mimeType = record.mimeType,
                    fileSize = record.fileSize,
                    direction = record.direction.name,
                    status = record.status.name,
                    peerName = record.peerName,
                    localUri = record.localUri,
                    sha256 = record.sha256,
                    sha256Verified = record.sha256Verified,
                    encrypted = record.encrypted,
                    durationMs = record.durationMs,
                    timestamp = System.currentTimeMillis()
                )
            )
        }
    }

    fun deleteHistoryItem(id: String) {
        viewModelScope.launch { historyRepo.delete(id) }
    }

    fun clearHistory() {
        viewModelScope.launch { historyRepo.clearAll() }
    }

    fun openFileUri(uriString: String?, mimeType: String) {
        if (uriString.isNullOrBlank()) return
        runCatching {
            val uri = Uri.parse(uriString)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mimeType.ifBlank { "*/*" })
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(intent)
        }.onFailure {
            _statusBanner.value = "No app found to open this file"
        }
    }

    // ---- Settings ----

    fun setDeviceName(name: String) = viewModelScope.launch {
        settingsRepo.updateDeviceName(name)
        refreshQrCodes()
    }

    fun setEncryptionEnabled(enabled: Boolean) = viewModelScope.launch {
        settingsRepo.updateEncryptionEnabled(enabled)
    }

    fun setVerifySha256(enabled: Boolean) = viewModelScope.launch {
        settingsRepo.updateVerifySha256(enabled)
    }

    fun setTransferPort(port: Int) = viewModelScope.launch {
        settingsRepo.updateTransferPort(port)
        refreshQrCodes()
    }

    fun setWebSharePort(port: Int) = viewModelScope.launch {
        settingsRepo.updateWebSharePort(port)
        refreshQrCodes()
    }

    fun setChunkSizeKb(sizeKb: Int) = viewModelScope.launch {
        settingsRepo.updateChunkSizeKb(sizeKb)
    }

    fun setDarkTheme(dark: Boolean) = viewModelScope.launch {
        settingsRepo.updateDarkTheme(dark)
    }

    override fun onCleared() {
        super.onCleared()
        transferEngine.stopServer()
        webShareServer.stop()
        lanDiscovery.stopDiscovery()
        lanDiscovery.unregister()
        wifiDirect.stopAndRelease()
        wifiJoiner.release()
        hotspotManager.stopHotspot()
        TransferForegroundService.stop(ctx)
    }
}
