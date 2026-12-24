package com.pulseshare.app.data.repo

import android.content.ContentUris
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.pulseshare.app.data.model.FileCategory
import com.pulseshare.app.data.model.ShareableFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class DeviceMediaRepository(private val context: Context) {

    suspend fun loadCategory(category: FileCategory): List<ShareableFile> = withContext(Dispatchers.IO) {
        runCatching {
            when (category) {
                FileCategory.PHOTO -> queryMedia(
                    uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    category = FileCategory.PHOTO,
                    defaultMime = "image/jpeg"
                )
                FileCategory.VIDEO -> queryMedia(
                    uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    category = FileCategory.VIDEO,
                    defaultMime = "video/mp4"
                )
                FileCategory.AUDIO -> queryMedia(
                    uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    category = FileCategory.AUDIO,
                    defaultMime = "audio/mpeg"
                )
                FileCategory.APP -> queryInstalledApps()
                FileCategory.DOCUMENT -> queryDocuments()
            }
        }.getOrDefault(emptyList())
    }

    private fun queryMedia(
        uri: Uri,
        category: FileCategory,
        defaultMime: String,
        limit: Int = 5000
    ): List<ShareableFile> {
        val result = mutableListOf<ShareableFile>()
        val projection = listOfNotNull(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.Video.Media.DURATION.takeIf { category == FileCategory.VIDEO }
        ).toTypedArray()
        val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"

        context.contentResolver.query(uri, projection, null, null, sortOrder)?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val modIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)

            while (cursor.moveToNext() && result.size < limit) {
                val id = cursor.getLong(idIdx)
                val name = cursor.getString(nameIdx) ?: continue
                val size = cursor.getLong(sizeIdx)
                if (size <= 0L) continue
                val mime = cursor.getString(mimeIdx) ?: defaultMime
                val modified = cursor.getLong(modIdx) * 1000L
                val durIdx = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                val itemUri = ContentUris.withAppendedId(uri, id)
                result.add(
                    ShareableFile(
                        id = "${category.name}_$id",
                        uri = itemUri,
                        name = name,
                        sizeBytes = size,
                        mimeType = mime,
                        category = category,
                        lastModified = modified,
                        durationMs = if (durIdx >= 0) cursor.getLong(durIdx) else 0L
                    )
                )
            }
        }
        return result
    }

    private fun queryDocuments(limit: Int = 2000): List<ShareableFile> {
        val result = mutableListOf<ShareableFile>()
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.DATE_MODIFIED
        )
        val selection = "${MediaStore.Files.FileColumns.SIZE} > 0 AND (" +
            "${MediaStore.Files.FileColumns.MIME_TYPE} LIKE 'application/%' OR " +
            "${MediaStore.Files.FileColumns.MIME_TYPE} LIKE 'text/%')"
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"

        context.contentResolver.query(uri, projection, selection, null, sortOrder)?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
            val modIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)

            while (cursor.moveToNext() && result.size < limit) {
                val id = cursor.getLong(idIdx)
                val name = cursor.getString(nameIdx) ?: continue
                val size = cursor.getLong(sizeIdx)
                val mime = cursor.getString(mimeIdx) ?: "application/octet-stream"
                val modified = cursor.getLong(modIdx) * 1000L
                val itemUri = ContentUris.withAppendedId(uri, id)
                result.add(
                    ShareableFile(
                        id = "DOC_$id",
                        uri = itemUri,
                        name = name,
                        sizeBytes = size,
                        mimeType = mime,
                        category = FileCategory.DOCUMENT,
                        lastModified = modified
                    )
                )
            }
        }
        return result
    }

    private fun queryInstalledApps(): List<ShareableFile> {
        val pm = context.packageManager
        val apps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }
        return apps
            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.sourceDir != null }
            .mapNotNull { info ->
                val apkFile = File(info.sourceDir)
                if (!apkFile.exists() || apkFile.length() <= 0L) return@mapNotNull null
                val label = pm.getApplicationLabel(info).toString()
                val version = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageInfo(info.packageName, PackageManager.PackageInfoFlags.of(0)).versionName
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageInfo(info.packageName, 0).versionName
                    }
                }.getOrNull().orEmpty()
                ShareableFile(
                    id = "APP_${info.packageName}",
                    uri = Uri.fromFile(apkFile),
                    name = "${label.replace(Regex("[\\\\/:*?\"<>|]"), "_")}.apk",
                    sizeBytes = apkFile.length(),
                    mimeType = "application/vnd.android.package-archive",
                    category = FileCategory.APP,
                    lastModified = apkFile.lastModified(),
                    subtitle = if (version.isNotBlank()) "v$version • ${info.packageName}" else info.packageName
                )
            }
            .sortedBy { it.name.lowercase() }
    }

    fun resolveUri(uri: Uri): ShareableFile? {
        return runCatching {
            var name = "file_${System.currentTimeMillis()}"
            var size = 0L
            if (uri.scheme == "content") {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) cursor.getString(nameIdx)?.let { name = it }
                        if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
                    }
                }
            } else if (uri.scheme == "file" && uri.path != null) {
                val f = File(uri.path!!)
                name = f.name
                size = f.length()
            }
            val mime = context.contentResolver.getType(uri)
                ?: MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
                ?: "application/octet-stream"
            val category = when {
                mime.startsWith("image/") -> FileCategory.PHOTO
                mime.startsWith("video/") -> FileCategory.VIDEO
                mime.startsWith("audio/") -> FileCategory.AUDIO
                mime == "application/vnd.android.package-archive" || name.endsWith(".apk", true) -> FileCategory.APP
                else -> FileCategory.DOCUMENT
            }
            ShareableFile(
                id = "URI_${UUID.randomUUID()}",
                uri = uri,
                name = name,
                sizeBytes = size,
                mimeType = mime,
                category = category
            )
        }.getOrNull()
    }
}
