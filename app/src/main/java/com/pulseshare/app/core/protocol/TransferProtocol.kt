package com.pulseshare.app.core.protocol

import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * PulseShare binary wire protocol v2:
 *  - Magic header ("PSH1") + version byte
 *  - Transfer metadata header (id, sanitized name, mimeType, fileSize, senderName, encrypted, salt, iv, expectedSha256)
 *  - Header ends with HMAC proof that the sender knows the pairing PIN
 *  - Receiver sends status response (READY + resumeOffset, or REJECTED + reason)
 *  - Framed chunks: chunkLen (Int), chunkIndex (Long), payloadBytes (end marker chunkLen == 0)
 *  - Receiver verifies SHA-256 & sends final ACK (OK / ERROR + message)
 */
object TransferProtocol {
    const val MAGIC = "PSH1"
    const val VERSION: Byte = 2

    const val REASON_BAD_PIN = "BAD_PIN"
    const val REASON_LOCKED = "LOCKED"
    const val REASON_CANCELLED = "CANCELLED"

    const val RESPONSE_READY: Byte = 1
    const val RESPONSE_REJECTED: Byte = 2

    const val ACK_OK: Byte = 1
    const val ACK_FAILED: Byte = 2

    data class TransferHeader(
        val transferId: String,
        val fileName: String,
        val mimeType: String,
        val fileSize: Long,
        val senderName: String,
        val encrypted: Boolean,
        val salt: ByteArray,
        val iv: ByteArray,
        val expectedSha256: String,
        val authProof: ByteArray = ByteArray(0)
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is TransferHeader) return false
            return transferId == other.transferId &&
                fileName == other.fileName &&
                mimeType == other.mimeType &&
                fileSize == other.fileSize &&
                senderName == other.senderName &&
                encrypted == other.encrypted &&
                salt.contentEquals(other.salt) &&
                iv.contentEquals(other.iv) &&
                expectedSha256 == other.expectedSha256 &&
                authProof.contentEquals(other.authProof)
        }

        override fun hashCode(): Int {
            var result = transferId.hashCode()
            result = 31 * result + fileName.hashCode()
            result = 31 * result + mimeType.hashCode()
            result = 31 * result + fileSize.hashCode()
            result = 31 * result + senderName.hashCode()
            result = 31 * result + encrypted.hashCode()
            result = 31 * result + salt.contentHashCode()
            result = 31 * result + iv.contentHashCode()
            result = 31 * result + expectedSha256.hashCode()
            result = 31 * result + authProof.contentHashCode()
            return result
        }
    }

    fun writeHeader(out: DataOutputStream, header: TransferHeader) {
        out.writeBytes(MAGIC)
        out.writeByte(VERSION.toInt())
        out.writeUTF(header.transferId)
        out.writeUTF(header.fileName)
        out.writeUTF(header.mimeType)
        out.writeLong(header.fileSize)
        out.writeUTF(header.senderName)
        out.writeBoolean(header.encrypted)
        out.writeInt(header.salt.size)
        if (header.salt.isNotEmpty()) out.write(header.salt)
        out.writeInt(header.iv.size)
        if (header.iv.isNotEmpty()) out.write(header.iv)
        out.writeUTF(header.expectedSha256)
        out.writeInt(header.authProof.size)
        out.write(header.authProof)
        out.flush()
    }

    fun readHeader(input: DataInputStream): TransferHeader {
        val magicBytes = ByteArray(4)
        input.readFully(magicBytes)
        val magic = String(magicBytes, Charsets.US_ASCII)
        require(magic == MAGIC) { "Invalid PulseShare protocol magic: $magic" }

        val version = input.readByte()
        require(version == VERSION) { "Unsupported protocol version: $version" }

        val transferId = input.readUTF()
        val fileName = input.readUTF()
        val mimeType = input.readUTF()
        val fileSize = input.readLong()
        require(fileSize >= 0L) { "Negative file size in header" }
        val senderName = input.readUTF()
        val encrypted = input.readBoolean()

        val saltLen = input.readInt()
        require(saltLen in 0..64) { "Invalid salt length: $saltLen" }
        val salt = ByteArray(saltLen).also { if (saltLen > 0) input.readFully(it) }

        val ivLen = input.readInt()
        require(ivLen in 0..32) { "Invalid IV length: $ivLen" }
        val iv = ByteArray(ivLen).also { if (ivLen > 0) input.readFully(it) }

        val expectedSha256 = input.readUTF()
        val proofLen = input.readInt()
        require(proofLen in 0..64) { "Invalid proof length: $proofLen" }
        val authProof = ByteArray(proofLen).also { input.readFully(it) }

        return TransferHeader(
            transferId = transferId,
            fileName = fileName,
            mimeType = mimeType,
            fileSize = fileSize,
            senderName = senderName,
            encrypted = encrypted,
            salt = salt,
            iv = iv,
            expectedSha256 = expectedSha256,
            authProof = authProof
        )
    }

    fun writeReadyResponse(out: DataOutputStream, resumeOffset: Long) {
        out.writeByte(RESPONSE_READY.toInt())
        out.writeLong(resumeOffset)
        out.flush()
    }

    fun writeRejectedResponse(out: DataOutputStream, reason: String) {
        out.writeByte(RESPONSE_REJECTED.toInt())
        out.writeUTF(reason)
        out.flush()
    }
}
