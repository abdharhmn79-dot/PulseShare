package com.pulseshare.app.data.model

import android.os.Build

data class AppSettings(
    val deviceName: String = Build.MODEL ?: "Android Device",
    val encryptionEnabled: Boolean = true,
    val verifySha256: Boolean = true,
    val transferPort: Int = DevicePeer.DEFAULT_TRANSFER_PORT,
    val webSharePort: Int = DevicePeer.DEFAULT_WEBSHARE_PORT,
    val chunkSizeKb: Int = 512,
    val darkTheme: Boolean = true
)
