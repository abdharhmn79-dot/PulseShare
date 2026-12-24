package com.pulseshare.app.core.crypto

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Provides authenticated encryption (AES-256-GCM) derived from the session pairing PIN
 * plus SHA-256 integrity hashing so PulseShare prevents eavesdropping and tampering
 * on local Wi-Fi / P2P links.
 */
object TransferCrypto {
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PBKDF2_ITERATIONS = 10_000
    private const val KEY_LENGTH_BITS = 256
    const val SALT_LENGTH_BYTES = 16
    const val IV_LENGTH_BYTES = 12
    const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    fun generatePairingPin(): String {
        val code = 100_000 + secureRandom.nextInt(900_000)
        return code.toString()
    }

    fun generateSalt(): ByteArray = ByteArray(SALT_LENGTH_BYTES).also { secureRandom.nextBytes(it) }

    fun generateIv(): ByteArray = ByteArray(IV_LENGTH_BYTES).also { secureRandom.nextBytes(it) }

    fun deriveSessionKey(pin: String, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
        val encoded = factory.generateSecret(spec).encoded
        return SecretKeySpec(encoded, "AES")
    }

    /** Proves knowledge of the PIN-derived key, binding it to this transfer's metadata. */
    fun authProof(key: SecretKey, transferId: String, fileName: String, fileSize: Long, encrypted: Boolean): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.encoded, "HmacSHA256"))
        return mac.doFinal("$transferId\n$fileName\n$fileSize\n$encrypted".toByteArray(Charsets.UTF_8))
    }

    fun encryptChunk(
        plainBytes: ByteArray,
        length: Int,
        key: SecretKey,
        baseIv: ByteArray,
        chunkIndex: Long
    ): ByteArray {
        val iv = deriveChunkIv(baseIv, chunkIndex)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(plainBytes, 0, length)
    }

    fun decryptChunk(
        cipherBytes: ByteArray,
        key: SecretKey,
        baseIv: ByteArray,
        chunkIndex: Long
    ): ByteArray {
        val iv = deriveChunkIv(baseIv, chunkIndex)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(cipherBytes)
    }

    /**
     * Derives a unique nonce per chunk by XORing the 64-bit chunk index into the last 8 bytes of baseIv.
     * Guarantees GCM nonce uniqueness across every frame in a transfer session.
     */
    fun deriveChunkIv(baseIv: ByteArray, chunkIndex: Long): ByteArray {
        require(baseIv.size == IV_LENGTH_BYTES) { "Base IV must be $IV_LENGTH_BYTES bytes" }
        val iv = baseIv.copyOf()
        for (i in 0 until 8) {
            val shift = (7 - i) * 8
            iv[4 + i] = (iv[4 + i].toInt() xor ((chunkIndex ushr shift) and 0xFFL).toInt()).toByte()
        }
        return iv
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }

    fun formatBytesDigest(digest: ByteArray): String {
        return digest.joinToString("") { "%02x".format(it) }
    }
}
