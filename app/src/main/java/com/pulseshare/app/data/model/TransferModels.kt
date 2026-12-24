package com.pulseshare.app.data.model

enum class TransferDirection {
    SENT,
    RECEIVED
}

enum class TransferStatus {
    QUEUED,
    CONNECTING,
    IN_PROGRESS,
    VERIFYING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class ActiveTransfer(
    val id: String,
    val fileName: String,
    val fileSize: Long,
    val bytesTransferred: Long,
    val speedBytesPerSec: Long,
    val direction: TransferDirection,
    val peerName: String,
    val status: TransferStatus,
    val encrypted: Boolean = true,
    val sha256Verified: Boolean = false,
    val errorMessage: String? = null,
    val savedUri: String? = null
) {
    val isRunning: Boolean
        get() = status != TransferStatus.COMPLETED && status != TransferStatus.FAILED &&
            status != TransferStatus.CANCELLED

    val progress: Float
        get() = if (fileSize <= 0L) 0f else (bytesTransferred.toFloat() / fileSize.toFloat()).coerceIn(0f, 1f)

    val etaSeconds: Long
        get() {
            val remaining = (fileSize - bytesTransferred).coerceAtLeast(0L)
            return if (speedBytesPerSec > 0L) remaining / speedBytesPerSec else 0L
        }
}
