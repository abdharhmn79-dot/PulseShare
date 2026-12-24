package com.pulseshare.app

import com.pulseshare.app.core.crypto.TransferCrypto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferCryptoTest {

    @Test
    fun pairingPin_isSixDigits() {
        val pin = TransferCrypto.generatePairingPin()
        assertEquals(6, pin.length)
        assertTrue(pin.all { it.isDigit() })
    }

    @Test
    fun encryptDecryptChunk_roundTripsCleanly() {
        val pin = "482913"
        val salt = TransferCrypto.generateSalt()
        val iv = TransferCrypto.generateIv()
        val key = TransferCrypto.deriveSessionKey(pin, salt)
        val plain = "Hello PulseShare — مرحباً نبض شير!".toByteArray(Charsets.UTF_8)

        val encrypted = TransferCrypto.encryptChunk(plain, plain.size, key, iv, chunkIndex = 7L)
        assertFalse(plain.contentEquals(encrypted))

        val decrypted = TransferCrypto.decryptChunk(encrypted, key, iv, chunkIndex = 7L)
        assertArrayEquals(plain, decrypted)
    }

    @Test(expected = Exception::class)
    fun decryptChunk_withWrongPin_failsAuthentication() {
        val salt = TransferCrypto.generateSalt()
        val iv = TransferCrypto.generateIv()
        val key1 = TransferCrypto.deriveSessionKey("123456", salt)
        val key2 = TransferCrypto.deriveSessionKey("654321", salt)
        val plain = "secret payload".toByteArray(Charsets.UTF_8)

        val encrypted = TransferCrypto.encryptChunk(plain, plain.size, key1, iv, 0L)
        TransferCrypto.decryptChunk(encrypted, key2, iv, 0L)
    }

    @Test
    fun deriveChunkIv_changesPerChunkIndex() {
        val base = TransferCrypto.generateIv()
        val iv0 = TransferCrypto.deriveChunkIv(base, 0L)
        val iv1 = TransferCrypto.deriveChunkIv(base, 1L)
        assertNotEquals(iv0.toList(), iv1.toList())
    }

    @Test
    fun sha256Hex_matchesKnownVector() {
        val hash = TransferCrypto.sha256Hex("abc".toByteArray(Charsets.UTF_8))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", hash)
    }
}
