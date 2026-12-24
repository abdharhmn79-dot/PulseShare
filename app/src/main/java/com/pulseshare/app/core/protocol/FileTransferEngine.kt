package com.pulseshare.app.core.protocol

import android.content.ContentValues
import android.content.Context
import android.net.Network
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.pulseshare.app.R
import com.pulseshare.app.core.crypto.TransferCrypto
import com.pulseshare.app.core.net.NetworkUtils
import com.pulseshare.app.core.util.Formatters
import com.pulseshare.app.data.model.ActiveTransfer
import com.pulseshare.app.data.model.ShareableFile
import com.pulseshare.app.data.model.TransferDirection
import com.pulseshare.app.data.model.TransferStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID

data class CompletedTransferRecord(
    val id: String,
    val fileName: String,
    val mimeType: String,
    val fileSize: Long,
    val direction: TransferDirection,
    val status: TransferStatus,
    val peerName: String,
    val localUri: String?,
    val sha256: String?,
    val sha256Verified: Boolean,
    val encrypted: Boolean,
    val durationMs: Long
)

/**
 * High-throughput TCP P2P transfer engine supporting:
 * - Chunked buffered streaming (32–512 KB)
 * - Optional AES-256-GCM per-chunk authenticated encryption
 * - SHA-256 end-to-end integrity verification
 * - Safe internal staging to prevent Man-in-the-Disk APK spoofing
 * - Byte-offset resume if a transfer is retried after a drop
 */
class FileTransferEngine(
    private val context: Context,
    private val onProgress: (ActiveTransfer) -> Unit,
    private val onCompleted: (CompletedTransferRecord) -> Unit
) {
    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null

    private val liveSockets = java.util.Collections.synchronizedSet(mutableSetOf<Socket>())

    @Volatile
    private var cancelGeneration = 0

    // Senders cut off by the receiver are refused briefly, or their retry would undo the cancel.
    private val refusedUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Stops every running send and receive by closing its socket. */
    fun cancelTransfers() {
        cancelGeneration++
        val until = System.currentTimeMillis() + 15_000
        synchronized(liveSockets) { liveSockets.toList() }
            .filter { it.localPort == serverSocket?.localPort }
            .forEach { socket -> socket.inetAddress?.hostAddress?.let { refusedUntil[it] = until } }
        synchronized(liveSockets) { liveSockets.toList() }.forEach { runCatching { it.close() } }
    }

    // Partial files currently being written, so two identical transfers never share one.
    private val partsInUse = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    // Brute-force guard for the 6-digit PIN.
    private var badPinCount = 0
    private var lockedUntil = 0L

    @Synchronized
    private fun checkPin(valid: () -> Boolean): String? {
        val now = System.currentTimeMillis()
        if (now < lockedUntil) return TransferProtocol.REASON_LOCKED
        if (valid()) {
            badPinCount = 0
            return null
        }
        if (++badPinCount >= 5) {
            badPinCount = 0
            lockedUntil = now + 60_000
        }
        return TransferProtocol.REASON_BAD_PIN
    }

    private val stagingDir: File
        get() = File(context.cacheDir, "staging").apply { mkdirs() }

    private val receivedInternalDir: File
        get() = File(context.filesDir, "received").apply { mkdirs() }

    fun startServer(
        scope: CoroutineScope,
        port: Int,
        pairingPin: String,
        verifySha256: Boolean,
        onError: (String) -> Unit
    ) {
        stopServer()
        badPinCount = 0
        lockedUntil = 0L
        serverJob = scope.launch(Dispatchers.IO) {
            val expiry = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            stagingDir.listFiles()?.filter { it.lastModified() < expiry }?.forEach { it.delete() }
            try {
                val socket = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
                if (!isActive) { // stopped while binding
                    socket.close()
                    return@launch
                }
                serverSocket = socket
                while (isActive && !socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch(Dispatchers.IO) {
                        handleIncomingClient(client, pairingPin, verifySha256)
                    }
                }
            } catch (e: Exception) {
                if (e !is CancellationException) {
                    onError(e.message ?: "Receiver server failed")
                }
            }
        }
    }

    fun stopServer() {
        serverJob?.cancel()
        serverJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private suspend fun handleIncomingClient(
        socket: Socket,
        pairingPin: String,
        verifySha256: Boolean
    ) {
        val startTime = System.currentTimeMillis()
        var transferId = UUID.randomUUID().toString()
        var safeName = "incoming.bin"
        var mimeType = "application/octet-stream"
        var fileSize = 0L
        var peerName = socket.inetAddress?.hostAddress ?: "Unknown"
        var encrypted = false

        val generation = cancelGeneration
        liveSockets.add(socket)
        socket.use { s ->
            s.tcpNoDelay = true
            s.soTimeout = 30_000
            val input = DataInputStream(BufferedInputStream(s.getInputStream(), 256 * 1024))
            val output = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 64 * 1024))

            // A sender first probes reachability by connecting and closing; that is not a transfer.
            val header = try {
                TransferProtocol.readHeader(input)
            } catch (_: EOFException) {
                return
            } catch (_: Exception) {
                return // not a PulseShare v2 client
            }

            var stagedFile: File? = null
            var claimedPart: String? = null
            var resumable = false
            try {
                transferId = header.transferId
                safeName = Formatters.sanitizeFileName(header.fileName)
                mimeType = header.mimeType.ifBlank { "application/octet-stream" }
                fileSize = header.fileSize
                peerName = header.senderName.ifBlank { peerName }
                encrypted = header.encrypted

                if (header.salt.size != TransferCrypto.SALT_LENGTH_BYTES ||
                    (encrypted && header.iv.size != TransferCrypto.IV_LENGTH_BYTES)
                ) {
                    TransferProtocol.writeRejectedResponse(output, "Invalid security parameters")
                    return
                }
                val key = TransferCrypto.deriveSessionKey(pairingPin, header.salt)
                val rejection = checkPin {
                    MessageDigest.isEqual(
                        header.authProof,
                        TransferCrypto.authProof(key, header.transferId, header.fileName, header.fileSize, encrypted)
                    )
                }
                if (rejection != null) {
                    TransferProtocol.writeRejectedResponse(output, rejection)
                    return
                }
                val refused = refusedUntil[s.inetAddress?.hostAddress.orEmpty()] ?: 0L
                if (System.currentTimeMillis() < refused) {
                    TransferProtocol.writeRejectedResponse(output, TransferProtocol.REASON_CANCELLED)
                    return
                }
                val sessionKey = if (encrypted) key else null

                // Name partial files by content, so a retry finds them. Nothing from the network
                // shapes the path except through a hash.
                val contentKey = TransferCrypto.sha256Hex(
                    "${header.expectedSha256}|${header.fileName}|$fileSize".toByteArray(Charsets.UTF_8)
                )
                resumable = verifySha256 && header.expectedSha256.isNotBlank() && partsInUse.add(contentKey)
                if (resumable) claimedPart = contentKey
                val staged = File(stagingDir, (if (resumable) contentKey else UUID.randomUUID().toString()) + ".part")
                stagedFile = staged
                // Safe with encryption too: each connection has a fresh salt, IV and chunk counter,
                // and the SHA-256 of the whole file is verified at the end.
                val resumeOffset = if (resumable && staged.length() < fileSize) {
                    staged.length()
                } else {
                    staged.delete()
                    0L
                }

                TransferProtocol.writeReadyResponse(output, resumeOffset)

                var received = resumeOffset
                var nextIndex = 0L
                var lastTickTime = System.currentTimeMillis()
                var bytesSinceTick = 0L
                var speedBps = 0L
                val shaDigest = if (verifySha256 && header.expectedSha256.isNotBlank()) MessageDigest.getInstance("SHA-256") else null

                // Pre-hash existing bytes if resuming
                if (resumeOffset > 0L && shaDigest != null) {
                    FileInputStream(staged).use { existing ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val r = existing.read(buf)
                            if (r <= 0) break
                            shaDigest.update(buf, 0, r)
                        }
                    }
                }

                onProgress(
                    ActiveTransfer(
                        id = transferId,
                        fileName = safeName,
                        fileSize = fileSize,
                        bytesTransferred = received,
                        speedBytesPerSec = 0L,
                        direction = TransferDirection.RECEIVED,
                        peerName = peerName,
                        status = TransferStatus.IN_PROGRESS,
                        encrypted = encrypted
                    )
                )

                FileOutputStream(staged, resumeOffset > 0L).use { fos ->
                    while (true) {
                        val chunkLen = input.readInt()
                        if (chunkLen == 0) break
                        require(chunkLen in 1..(2 * 1024 * 1024)) { "Invalid chunk size: $chunkLen" }
                        val chunkIndex = input.readLong()
                        require(chunkIndex == nextIndex++) { "Chunk out of order" }
                        val rawChunk = ByteArray(chunkLen)
                        input.readFully(rawChunk)

                        val plainChunk = if (sessionKey != null) {
                            TransferCrypto.decryptChunk(rawChunk, sessionKey, header.iv, chunkIndex)
                        } else {
                            rawChunk
                        }

                        fos.write(plainChunk)
                        shaDigest?.update(plainChunk)
                        received += plainChunk.size
                        bytesSinceTick += plainChunk.size

                        val now = System.currentTimeMillis()
                        val elapsed = now - lastTickTime
                        if (elapsed >= 200L) {
                            speedBps = (bytesSinceTick * 1000L) / elapsed
                            lastTickTime = now
                            bytesSinceTick = 0L
                            onProgress(
                                ActiveTransfer(
                                    id = transferId,
                                    fileName = safeName,
                                    fileSize = fileSize,
                                    bytesTransferred = received,
                                    speedBytesPerSec = speedBps,
                                    direction = TransferDirection.RECEIVED,
                                    peerName = peerName,
                                    status = TransferStatus.IN_PROGRESS,
                                    encrypted = encrypted
                                )
                            )
                        }
                    }
                    fos.flush()
                }

                if (fileSize > 0L && received != fileSize) {
                    staged.delete()
                    output.writeByte(TransferProtocol.ACK_FAILED.toInt())
                    output.writeUTF("Incomplete file")
                    output.flush()
                    throw IllegalStateException("Incomplete file: $safeName")
                }

                onProgress(
                    ActiveTransfer(
                        id = transferId,
                        fileName = safeName,
                        fileSize = fileSize,
                        bytesTransferred = received,
                        speedBytesPerSec = speedBps,
                        direction = TransferDirection.RECEIVED,
                        peerName = peerName,
                        status = TransferStatus.VERIFYING,
                        encrypted = encrypted
                    )
                )

                val computedSha = shaDigest?.let { TransferCrypto.formatBytesDigest(it.digest()) }
                val expectedSha = header.expectedSha256
                val shaValid = if (verifySha256 && expectedSha.isNotBlank() && computedSha != null) {
                    TransferCrypto.constantTimeEquals(computedSha, expectedSha)
                } else {
                    true
                }

                if (!shaValid) {
                    staged.delete()
                    output.writeByte(TransferProtocol.ACK_FAILED.toInt())
                    output.writeUTF("SHA-256 verification failed")
                    output.flush()
                    throw SecurityException("SHA-256 integrity mismatch for $safeName")
                }

                // Atomically publish from private staging directory into safe Downloads/PulseShare
                val savedUri = publishStagedFile(staged, safeName, mimeType)
                staged.delete()

                output.writeByte(TransferProtocol.ACK_OK.toInt())
                output.writeUTF("OK")
                output.flush()

                val duration = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                onProgress(
                    ActiveTransfer(
                        id = transferId,
                        fileName = safeName,
                        fileSize = fileSize,
                        bytesTransferred = received,
                        speedBytesPerSec = (received * 1000L) / duration,
                        direction = TransferDirection.RECEIVED,
                        peerName = peerName,
                        status = TransferStatus.COMPLETED,
                        encrypted = encrypted,
                        sha256Verified = verifySha256 && expectedSha.isNotBlank(),
                        savedUri = savedUri
                    )
                )
                onCompleted(
                    CompletedTransferRecord(
                        id = transferId,
                        fileName = safeName,
                        mimeType = mimeType,
                        fileSize = received,
                        direction = TransferDirection.RECEIVED,
                        status = TransferStatus.COMPLETED,
                        peerName = peerName,
                        localUri = savedUri,
                        sha256 = computedSha,
                        sha256Verified = verifySha256 && expectedSha.isNotBlank(),
                        encrypted = encrypted,
                        durationMs = duration
                    )
                )
            } catch (e: Exception) {
                // Keep a partial file after a dropped link so the next attempt continues from it.
                if (!resumable || e is SecurityException) stagedFile?.delete()
                val duration = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                val msg = if (e.message?.contains("AEAD") == true || e.message?.contains("Tag mismatch") == true) {
                    "PIN mismatch or corrupted encrypted packet"
                } else {
                    e.message ?: "Receive failed"
                }
                onProgress(
                    ActiveTransfer(
                        id = transferId,
                        fileName = safeName,
                        fileSize = fileSize,
                        bytesTransferred = 0L,
                        speedBytesPerSec = 0L,
                        direction = TransferDirection.RECEIVED,
                        peerName = peerName,
                        status = if (generation != cancelGeneration) TransferStatus.CANCELLED else TransferStatus.FAILED,
                        encrypted = encrypted,
                        errorMessage = msg
                    )
                )
                onCompleted(
                    CompletedTransferRecord(
                        id = transferId,
                        fileName = safeName,
                        mimeType = mimeType,
                        fileSize = fileSize,
                        direction = TransferDirection.RECEIVED,
                        status = if (generation != cancelGeneration) TransferStatus.CANCELLED else TransferStatus.FAILED,
                        peerName = peerName,
                        localUri = null,
                        sha256 = null,
                        sha256Verified = false,
                        encrypted = encrypted,
                        durationMs = duration
                    )
                )
            } finally {
                claimedPart?.let { partsInUse.remove(it) }
                liveSockets.remove(s)
            }
        }
    }

    suspend fun sendFiles(
        host: String,
        port: Int,
        peerName: String,
        senderName: String,
        pairingPin: String,
        files: List<ShareableFile>,
        encrypted: Boolean,
        verifySha256: Boolean,
        chunkSizeKb: Int,
        network: Network? = null
    ) = withContext(Dispatchers.IO) {
        val chunkBytes = (chunkSizeKb.coerceIn(32, 512)) * 1024
        val slots = Semaphore(3)
        val generation = cancelGeneration
        val queue = files.map { UUID.randomUUID().toString() to it }
        queue.forEach { (id, file) ->
            onProgress(
                ActiveTransfer(
                    id = id,
                    fileName = Formatters.sanitizeFileName(file.name),
                    fileSize = file.sizeBytes,
                    bytesTransferred = 0L,
                    speedBytesPerSec = 0L,
                    direction = TransferDirection.SENT,
                    peerName = peerName,
                    status = TransferStatus.QUEUED,
                    encrypted = encrypted
                )
            )
        }
        coroutineScope {
            queue.forEach { (id, file) ->
                launch {
                    slots.withPermit {
                        if (generation != cancelGeneration) return@withPermit
                        sendSingleFile(
                            transferId = id,
                            generation = generation,
                            host = host,
                            port = port,
                            peerName = peerName,
                            senderName = senderName,
                            pairingPin = pairingPin,
                            file = file,
                            encrypted = encrypted,
                            verifySha256 = verifySha256,
                            chunkSizeBytes = chunkBytes,
                            network = network
                        )
                    }
                }
            }
        }
    }

    private suspend fun sendSingleFile(
        transferId: String,
        generation: Int,
        host: String,
        port: Int,
        peerName: String,
        senderName: String,
        pairingPin: String,
        file: ShareableFile,
        encrypted: Boolean,
        verifySha256: Boolean,
        chunkSizeBytes: Int,
        network: Network?
    ) {
        val startTime = System.currentTimeMillis()
        val safeName = Formatters.sanitizeFileName(file.name)

        onProgress(
            ActiveTransfer(
                id = transferId,
                fileName = safeName,
                fileSize = file.sizeBytes,
                bytesTransferred = 0L,
                speedBytesPerSec = 0L,
                direction = TransferDirection.SENT,
                peerName = peerName,
                status = TransferStatus.CONNECTING,
                encrypted = encrypted
            )
        )

        try {
            val expectedSha = if (verifySha256) computeSha256(file.uri) else ""
            val salt = TransferCrypto.generateSalt()
            val iv = if (encrypted) TransferCrypto.generateIv() else ByteArray(0)
            val key = TransferCrypto.deriveSessionKey(pairingPin, salt)
            val sessionKey = if (encrypted) key else null

            var attempt = 0
            while (true) try {
            NetworkUtils.openSocket(context, host, port, network, 10_000).use { socket ->
                liveSockets.add(socket)
                if (generation != cancelGeneration) throw CancellationException("Cancelled")
                try {
                socket.tcpNoDelay = true
                socket.soTimeout = 30_000

                val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), 256 * 1024))
                val input = DataInputStream(BufferedInputStream(socket.getInputStream(), 64 * 1024))

                val header = TransferProtocol.TransferHeader(
                    transferId = transferId,
                    fileName = safeName,
                    mimeType = file.mimeType,
                    fileSize = file.sizeBytes,
                    senderName = senderName,
                    encrypted = encrypted,
                    salt = salt,
                    iv = iv,
                    expectedSha256 = expectedSha,
                    authProof = TransferCrypto.authProof(key, transferId, safeName, file.sizeBytes, encrypted)
                )
                TransferProtocol.writeHeader(output, header)

                val response = input.readByte()
                if (response != TransferProtocol.RESPONSE_READY) {
                    val reason = runCatching { input.readUTF() }.getOrDefault("Rejected by receiver")
                    throw IllegalStateException(
                        when (reason) {
                            TransferProtocol.REASON_BAD_PIN -> context.getString(R.string.err_wrong_pin)
                            TransferProtocol.REASON_CANCELLED -> context.getString(R.string.err_cancelled_by_peer)
                            TransferProtocol.REASON_LOCKED -> context.getString(R.string.err_pin_locked)
                            else -> reason
                        }
                    )
                }

                val resumeOffset = input.readLong().coerceAtLeast(0L)
                var sent = resumeOffset
                var chunkIndex = 0L
                var lastTick = System.currentTimeMillis()
                var bytesSinceTick = 0L

                context.contentResolver.openInputStream(file.uri)?.use { stream ->
                    if (resumeOffset > 0L) {
                        var toSkip = resumeOffset
                        while (toSkip > 0L) {
                            val skipped = stream.skip(toSkip)
                            if (skipped <= 0L) {
                                if (stream.read() < 0) break
                                toSkip--
                                continue
                            }
                            toSkip -= skipped
                        }
                    }

                    val buffer = ByteArray(chunkSizeBytes)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break

                        val payload = if (sessionKey != null) {
                            TransferCrypto.encryptChunk(buffer, read, sessionKey, iv, chunkIndex)
                        } else if (read == buffer.size) {
                            buffer
                        } else {
                            buffer.copyOf(read)
                        }

                        output.writeInt(payload.size)
                        output.writeLong(chunkIndex)
                        output.write(payload)
                        chunkIndex++
                        sent += read
                        bytesSinceTick += read

                        val now = System.currentTimeMillis()
                        val elapsed = now - lastTick
                        if (elapsed >= 200L) {
                            val speedBps = (bytesSinceTick * 1000L) / elapsed
                            lastTick = now
                            bytesSinceTick = 0L
                            onProgress(
                                ActiveTransfer(
                                    id = transferId,
                                    fileName = safeName,
                                    fileSize = file.sizeBytes,
                                    bytesTransferred = sent,
                                    speedBytesPerSec = speedBps,
                                    direction = TransferDirection.SENT,
                                    peerName = peerName,
                                    status = TransferStatus.IN_PROGRESS,
                                    encrypted = encrypted
                                )
                            )
                        }
                    }

                    output.writeInt(0) // End-of-stream marker
                    output.flush()
                } ?: throw IllegalStateException("Cannot open file stream for $safeName")

                onProgress(
                    ActiveTransfer(
                        id = transferId,
                        fileName = safeName,
                        fileSize = file.sizeBytes,
                        bytesTransferred = sent,
                        speedBytesPerSec = 0L,
                        direction = TransferDirection.SENT,
                        peerName = peerName,
                        status = TransferStatus.VERIFYING,
                        encrypted = encrypted
                    )
                )

                // The receiver still has to verify and copy the file; large files take minutes.
                socket.soTimeout = 5 * 60_000
                val ack = input.readByte()
                val ackMsg = runCatching { input.readUTF() }.getOrDefault("")
                if (ack != TransferProtocol.ACK_OK) {
                    throw IllegalStateException("Receiver rejected file: $ackMsg")
                }

                val duration = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
                onProgress(
                    ActiveTransfer(
                        id = transferId,
                        fileName = safeName,
                        fileSize = file.sizeBytes,
                        bytesTransferred = sent,
                        speedBytesPerSec = (sent * 1000L) / duration,
                        direction = TransferDirection.SENT,
                        peerName = peerName,
                        status = TransferStatus.COMPLETED,
                        encrypted = encrypted,
                        sha256Verified = expectedSha.isNotBlank(),
                        savedUri = file.uri.toString()
                    )
                )
                onCompleted(
                    CompletedTransferRecord(
                        id = transferId,
                        fileName = safeName,
                        mimeType = file.mimeType,
                        fileSize = sent,
                        direction = TransferDirection.SENT,
                        status = TransferStatus.COMPLETED,
                        peerName = peerName,
                        localUri = file.uri.toString(),
                        sha256 = expectedSha.ifBlank { null },
                        sha256Verified = expectedSha.isNotBlank(),
                        encrypted = encrypted,
                        durationMs = duration
                    )
                )
                } finally {
                    liveSockets.remove(socket)
                }
            }
                break
            } catch (e: IOException) {
                // Dropped link: retry; the receiver reports how much it already has.
                if (generation != cancelGeneration || ++attempt >= 3) throw e
                delay(1_500L * attempt)
            }
        } catch (e: Exception) {
            val duration = (System.currentTimeMillis() - startTime).coerceAtLeast(1L)
            val cancelled = e is CancellationException || generation != cancelGeneration
            val status = if (cancelled) TransferStatus.CANCELLED else TransferStatus.FAILED
            onProgress(
                ActiveTransfer(
                    id = transferId,
                    fileName = safeName,
                    fileSize = file.sizeBytes,
                    bytesTransferred = 0L,
                    speedBytesPerSec = 0L,
                    direction = TransferDirection.SENT,
                    peerName = peerName,
                    status = status,
                    encrypted = encrypted,
                    errorMessage = if (cancelled) null else e.message ?: "Send failed"
                )
            )
            onCompleted(
                CompletedTransferRecord(
                    id = transferId,
                    fileName = safeName,
                    mimeType = file.mimeType,
                    fileSize = file.sizeBytes,
                    direction = TransferDirection.SENT,
                    status = status,
                    peerName = peerName,
                    localUri = file.uri.toString(),
                    sha256 = null,
                    sha256Verified = false,
                    encrypted = encrypted,
                    durationMs = duration
                )
            )
        }
    }

    private fun computeSha256(uri: Uri): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(128 * 1024)
        context.contentResolver.openInputStream(uri)?.use { stream ->
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return TransferCrypto.formatBytesDigest(digest.digest())
    }

    /**
     * Publishes a verified staged file into Download/PulseShare using MediaStore on Android 10+
     * or app-scoped external storage / FileProvider on older devices.
     */
    fun publishStagedFile(stagedFile: File, fileName: String, mimeType: String): String {
        val safeName = Formatters.sanitizeFileName(fileName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/PulseShare")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(stagedFile).use { input -> input.copyTo(out, 128 * 1024) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return uri.toString()
            }
        }
        val destFile = uniqueDestinationFile(receivedInternalDir, safeName)
        FileInputStream(stagedFile).use { input ->
            FileOutputStream(destFile).use { out -> input.copyTo(out, 128 * 1024) }
        }
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            destFile
        ).toString()
    }

    private fun uniqueDestinationFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var index = 1
        while (candidate.exists()) {
            val nextName = if (ext.isNotEmpty() && ext != name) "${base}_$index.$ext" else "${name}_$index"
            candidate = File(dir, nextName)
            index++
        }
        return candidate
    }
}
