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

    private val _localIp = MutableStateFlow(lanDiscovery.getPrimaryLocalIp())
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
        refreshQrCodes()
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun refreshLocalIp() {
        _localIp.value = hotspotInfo.value?.gatewayIp ?: lanDiscovery.getPrimaryLocalIp()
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
        val receivePayload = QrCodeGenerator.buildPairingPayload(
            host = hs?.gatewayIp ?: ip,
            port = s.transferPort,
            pin = pin,
            deviceName = s.deviceName,
            ssid = hs?.ssid,
            password = hs?.password
        )
        val webUrl = "http://${hs?.gatewayIp ?: ip}:${s.webSharePort}/?pin=$pin"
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

    /** Parses the receiver's pairing QR code and starts sending immediately. */
    fun sendFromQr(content: String) {
        val qr = runCatching { org.json.JSONObject(content) }.getOrNull()
        val host = qr?.optString("host").orEmpty()
        val port = qr?.optInt("port") ?: 0
        val pin = qr?.optString("pin").orEmpty()
        val isLocalIp = Regex("""^(10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)[0-9.]+$""").matches(host)
        if (qr?.optString("app") != "PulseShare" || !isLocalIp || port !in 1024..65535) {
            _statusBanner.value = ctx.getString(R.string.qr_invalid)
            return
        }
        val ssid = qr.optString("ssid")
        if (ssid.isNotBlank()) {
            _statusBanner.value = ctx.getString(R.string.qr_wifi_hint, ssid, qr.optString("pass"))
        }
        sendToPeer(
            com.pulseshare.app.data.model.DevicePeer(
                id = "qr_$host", name = qr.optString("name").ifBlank { host }, host = host,
                port = port, transport = com.pulseshare.app.data.model.PeerTransport.MANUAL_IP
            ),
            pin
        )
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
        wifiDirect.startDiscovery(settings.value.transferPort)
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
        if (!_isWebShareRunning.value) {
            TransferForegroundService.stop(ctx)
        }
    }

    fun toggleHotspot() {
        if (hotspotInfo.value != null) {
            hotspotManager.stopHotspot()
        } else {
            hotspotManager.startHotspot()
        }
        viewModelScope.launch {
            kotlinx.coroutines.delay(500)
            refreshLocalIp()
        }
    }

    // ---- Sending ----

    fun sendToPeer(peer: DevicePeer, pinOverride: String? = null) {
        val files = _selectedFiles.value
        if (files.isEmpty()) {
            _statusBanner.value = "Select at least one file first"
            return
        }
        val pinToUse = pinOverride?.trim()?.takeIf { it.isNotBlank() } ?: _pairingPin.value
        if (peer.transport == com.pulseshare.app.data.model.PeerTransport.WIFI_DIRECT && !peer.deviceAddress.isNullOrBlank()) {
            wifiDirect.connectToPeer(
                deviceAddress = peer.deviceAddress,
                onConnected = { host ->
                    launchSendJob(host, peer.port, peer.name, pinToUse, files)
                },
                onError = { err -> _statusBanner.value = err }
            )
        } else {
            launchSendJob(peer.host, peer.port, peer.name, pinToUse, files)
        }
    }

    fun sendToManualIp(host: String, pin: String) {
        val cleanHost = host.trim()
        if (cleanHost.isBlank()) {
            _statusBanner.value = "Enter a valid IP address"
            return
        }
        val files = _selectedFiles.value
        if (files.isEmpty()) {
            _statusBanner.value = "Select at least one file first"
            return
        }
        launchSendJob(cleanHost, settings.value.transferPort, cleanHost, pin.trim().ifBlank { _pairingPin.value }, files)
    }

    private fun launchSendJob(
        host: String,
        port: Int,
        peerName: String,
        pin: String,
        files: List<ShareableFile>
    ) {
        sendJob?.cancel()
        val s = settings.value
        TransferForegroundService.update(ctx, ctx.getString(R.string.app_name), "Connecting to $peerName…", 0)
        sendJob = viewModelScope.launch {
            transferEngine.sendFiles(
                host = host,
                port = port,
                peerName = peerName,
                senderName = s.deviceName,
                pairingPin = pin,
                files = files,
                encrypted = s.encryptionEnabled,
                verifySha256 = s.verifySha256,
                chunkSizeKb = s.chunkSizeKb
            )
            if (!_isReceiving.value && !_isWebShareRunning.value) {
                TransferForegroundService.stop(ctx)
            }
        }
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
            (listOf(progress) + filtered).take(6)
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
        hotspotManager.stopHotspot()
        TransferForegroundService.stop(ctx)
    }
}
