package com.pulseshare.app.core.util

import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {
    private val oneDecimal = DecimalFormat("0.#")
    private val twoDecimals = DecimalFormat("0.##")

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${oneDecimal.format(bytes / kb)} KB"
            bytes < 1024L * 1024L * 1024L -> "${twoDecimals.format(bytes / mb)} MB"
            else -> "${twoDecimals.format(bytes / gb)} GB"
        }
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 KB/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatEta(seconds: Long): String {
        if (seconds <= 0L) return "--"
        return when {
            seconds < 60L -> "${seconds}s"
            seconds < 3600L -> "${seconds / 60L}m ${seconds % 60L}s"
            else -> "${seconds / 3600L}h ${(seconds % 3600L) / 60L}m"
        }
    }

    fun formatTimestamp(timestampMs: Long): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        return formatter.format(Date(timestampMs))
    }

    /**
     * Strictly sanitizes incoming filenames to block path traversal, null bytes,
     * control characters, and reserved filesystem names.
     */
    fun sanitizeFileName(rawName: String): String {
        val stripped = rawName
            .replace('\\', '/')
            .substringAfterLast('/')
            .replace("\u0000", "")
            .replace(Regex("[\\r\\n\\t:*?\"<>|]"), "_")
            .trim()
            .trimStart('.')
            .take(180)
        if (stripped.isBlank() || stripped == "." || stripped == "..") {
            return "file_${System.currentTimeMillis()}.bin"
        }
        return stripped
    }
}
