package com.pulseshare.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "transfers")
data class TransferEntity(
    @PrimaryKey
    val id: String,
    val fileName: String,
    val mimeType: String,
    val fileSize: Long,
    val direction: String,       // SENT or RECEIVED
    val status: String,          // COMPLETED, FAILED, CANCELLED
    val peerName: String,
    val localUri: String?,
    val sha256: String?,
    val sha256Verified: Boolean,
    val encrypted: Boolean,
    val durationMs: Long,
    val timestamp: Long
)
