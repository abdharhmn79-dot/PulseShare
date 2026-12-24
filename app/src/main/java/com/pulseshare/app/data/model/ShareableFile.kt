package com.pulseshare.app.data.model

import android.net.Uri

enum class FileCategory {
    PHOTO,
    VIDEO,
    AUDIO,
    APP,
    DOCUMENT
}

data class ShareableFile(
    val id: String,
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String,
    val category: FileCategory,
    val lastModified: Long = 0L,
    val subtitle: String = "",
    val durationMs: Long = 0L
)
