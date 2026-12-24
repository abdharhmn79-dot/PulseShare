package com.pulseshare.app.core.discovery

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.pulseshare.app.core.net.NetworkUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class HotspotInfo(
    val ssid: String,
    val password: String,
    val gatewayIp: String
)

/**
 * Manages Android's LocalOnlyHotspot API (Android 8.0+) as a fallback offline transfer AP
 * for cross-platform sharing with PCs, iOS devices, and browsers without a router.
 */
class LocalHotspotManager(context: Context) {

    private val wifiManager =
        context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    private val _hotspotInfo = MutableStateFlow<HotspotInfo?>(null)
    val hotspotInfo: StateFlow<HotspotInfo?> = _hotspotInfo.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    @SuppressLint("MissingPermission")
    fun startHotspot() {
        if (reservation != null) return
        _error.value = null
        val before = NetworkUtils.localAddresses().toSet()
        runCatching {
            wifiManager.startLocalOnlyHotspot(
                object : WifiManager.LocalOnlyHotspotCallback() {
                    override fun onStarted(res: WifiManager.LocalOnlyHotspotReservation) {
                        reservation = res
                        val ssid: String
                        val pass: String
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            val cfg = res.softApConfiguration
                            ssid = cfg.ssid.orEmpty()
                            pass = cfg.passphrase.orEmpty()
                        } else {
                            @Suppress("DEPRECATION")
                            val cfg = res.wifiConfiguration
                            ssid = cfg?.SSID?.trim('"').orEmpty()
                            pass = cfg?.preSharedKey?.trim('"').orEmpty()
                        }
                        publishWhenAddressed(res, ssid, pass, before)
                    }

                    override fun onStopped() {
                        reservation = null
                        _hotspotInfo.value = null
                    }

                    override fun onFailed(reason: Int) {
                        reservation = null
                        _hotspotInfo.value = null
                        _error.value = "Could not start hotspot (code $reason). Ensure Wi-Fi is enabled."
                    }
                },
                Handler(Looper.getMainLooper())
            )
        }.onFailure {
            _error.value = it.message ?: "Local hotspot unavailable"
        }
    }

    /**
     * The hotspot subnet is random on Android 11+, so read it from the new interface.
     * The address can appear a moment after onStarted, hence the retries.
     */
    private fun publishWhenAddressed(
        owner: WifiManager.LocalOnlyHotspotReservation,
        ssid: String,
        password: String,
        before: Set<String>,
        attempt: Int = 0
    ) {
        if (reservation !== owner) return
        val now = NetworkUtils.localAddresses()
        val address = now.firstOrNull { it !in before } ?: now.firstOrNull().takeIf { attempt >= 10 }
        if (address != null || attempt >= 10) {
            _hotspotInfo.value = HotspotInfo(ssid, password, address.orEmpty())
        } else {
            Handler(Looper.getMainLooper()).postDelayed(
                { publishWhenAddressed(owner, ssid, password, before, attempt + 1) },
                300
            )
        }
    }

    fun stopHotspot() {
        runCatching { reservation?.close() }
        reservation = null
        _hotspotInfo.value = null
    }
}
