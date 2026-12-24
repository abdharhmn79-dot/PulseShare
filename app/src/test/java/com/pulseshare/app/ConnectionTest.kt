package com.pulseshare.app

import com.pulseshare.app.core.crypto.TransferCrypto
import com.pulseshare.app.core.net.AddressRules
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionTest {

    @Test
    fun onlyPrivateAddressesAreAccepted() {
        assertTrue(AddressRules.isPrivateIpv4("192.168.49.1"))
        assertTrue(AddressRules.isPrivateIpv4("172.20.1.5"))
        assertFalse(AddressRules.isPrivateIpv4("8.8.8.8"))
        assertFalse(AddressRules.isPrivateIpv4("192.168.1.999"))
    }

    @Test
    fun cellularIsExcludedAndHotspotPreferred() {
        assertNull(AddressRules.interfaceRank("rmnet_data0"))
        assertTrue(AddressRules.interfaceRank("ap0")!! < AddressRules.interfaceRank("wlan0")!!)
    }

    @Test
    fun authProofDependsOnPin() {
        val salt = TransferCrypto.generateSalt()
        fun proof(pin: String) =
            TransferCrypto.authProof(TransferCrypto.deriveSessionKey(pin, salt), "id", "a.txt", 1L, true)
        assertArrayEquals(proof("123456"), proof("123456"))
        assertFalse(proof("123456").contentEquals(proof("654321")))
    }
}
