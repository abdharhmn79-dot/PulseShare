package com.pulseshare.app

import com.pulseshare.app.core.crypto.TransferCrypto
import com.pulseshare.app.core.protocol.TransferProtocol
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

class TransferProtocolTest {

    @Test
    fun headerSerialization_roundTripsCleanly() {
        val original = TransferProtocol.TransferHeader(
            transferId = "tx-001",
            fileName = "vacation.mp4",
            mimeType = "video/mp4",
            fileSize = 104_857_600L,
            senderName = "Pixel 9",
            encrypted = true,
            salt = TransferCrypto.generateSalt(),
            iv = TransferCrypto.generateIv(),
            expectedSha256 = "abcdef123456"
        )

        val baos = ByteArrayOutputStream()
        TransferProtocol.writeHeader(DataOutputStream(baos), original)

        val decoded = TransferProtocol.readHeader(DataInputStream(ByteArrayInputStream(baos.toByteArray())))
        assertEquals(original, decoded)
    }

    @Test(expected = IllegalArgumentException::class)
    fun readHeader_rejectsInvalidMagic() {
        val bad = "BAD!".toByteArray(Charsets.US_ASCII)
        TransferProtocol.readHeader(DataInputStream(ByteArrayInputStream(bad)))
    }
}
