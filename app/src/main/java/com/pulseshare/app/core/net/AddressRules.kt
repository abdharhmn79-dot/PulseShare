package com.pulseshare.app.core.net

/** Pure (JVM-testable) rules for choosing which local addresses a peer can reach. */
object AddressRules {

    private val privateIpv4 = Regex(
        """^(10(\.\d{1,3}){3}|192\.168(\.\d{1,3}){2}|172\.(1[6-9]|2\d|3[01])(\.\d{1,3}){2})$"""
    )

    fun isPrivateIpv4(host: String): Boolean =
        privateIpv4.matches(host) && host.split('.').all { it.toInt() in 0..255 }

    /** Lower is better. Null means the interface can never be reached by a nearby peer. */
    fun interfaceRank(name: String): Int? {
        val n = name.lowercase()
        return when {
            listOf("rmnet", "ccmni", "pdp", "tun", "ppp", "clat", "v4-", "dummy").any { n.startsWith(it) } -> null
            n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("softap") -> 0
            n == "wlan0" -> 1
            n.startsWith("wlan") || n.startsWith("eth") -> 2
            n.startsWith("p2p") -> 3
            else -> 4
        }
    }

    fun samePrefix(a: ByteArray, b: ByteArray, prefixLength: Int): Boolean {
        if (a.size != b.size || prefixLength !in 1..a.size * 8) return false
        return (0 until prefixLength).all { bit ->
            val mask = 0x80 ushr (bit % 8)
            (a[bit / 8].toInt() and mask) == (b[bit / 8].toInt() and mask)
        }
    }
}
