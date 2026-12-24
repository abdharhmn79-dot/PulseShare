package com.pulseshare.app.data.prefs

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pulseshare.app.data.model.AppSettings
import com.pulseshare.app.data.model.DevicePeer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "pulseshare_settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val ENCRYPTION_ENABLED = booleanPreferencesKey("encryption_enabled")
        val VERIFY_SHA256 = booleanPreferencesKey("verify_sha256")
        val TRANSFER_PORT = intPreferencesKey("transfer_port")
        val WEBSHARE_PORT = intPreferencesKey("webshare_port")
        val CHUNK_SIZE_KB = intPreferencesKey("chunk_size_kb")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            deviceName = prefs[Keys.DEVICE_NAME]?.takeIf { it.isNotBlank() }
                ?: (Build.MODEL ?: "Android Device"),
            encryptionEnabled = prefs[Keys.ENCRYPTION_ENABLED] ?: true,
            verifySha256 = prefs[Keys.VERIFY_SHA256] ?: true,
            transferPort = (prefs[Keys.TRANSFER_PORT] ?: DevicePeer.DEFAULT_TRANSFER_PORT)
                .coerceIn(1024, 65535),
            webSharePort = (prefs[Keys.WEBSHARE_PORT] ?: DevicePeer.DEFAULT_WEBSHARE_PORT)
                .coerceIn(1024, 65535),
            chunkSizeKb = (prefs[Keys.CHUNK_SIZE_KB] ?: 512).coerceIn(32, 512),
            darkTheme = prefs[Keys.DARK_THEME] ?: true
        )
    }

    suspend fun updateDeviceName(name: String) {
        context.dataStore.edit { it[Keys.DEVICE_NAME] = name.trim().take(32) }
    }

    suspend fun updateEncryptionEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ENCRYPTION_ENABLED] = enabled }
    }

    suspend fun updateVerifySha256(enabled: Boolean) {
        context.dataStore.edit { it[Keys.VERIFY_SHA256] = enabled }
    }

    suspend fun updateTransferPort(port: Int) {
        context.dataStore.edit { it[Keys.TRANSFER_PORT] = port.coerceIn(1024, 65535) }
    }

    suspend fun updateWebSharePort(port: Int) {
        context.dataStore.edit { it[Keys.WEBSHARE_PORT] = port.coerceIn(1024, 65535) }
    }

    suspend fun updateChunkSizeKb(sizeKb: Int) {
        context.dataStore.edit { it[Keys.CHUNK_SIZE_KB] = sizeKb.coerceIn(32, 512) }
    }

    suspend fun updateDarkTheme(dark: Boolean) {
        context.dataStore.edit { it[Keys.DARK_THEME] = dark }
    }
}
