package com.naru.scanner.util

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * بيحفظ الصور في معرض الموبايل: Pictures/Naru Scanner/<اسم الفولدر>
 * أندرويد 10 وأحدث: من غير أي صلاحيات. أندرويد 8 و9: محتاج صلاحية التخزين.
 */
object MediaSaver {
    const val ROOT = "Naru Scanner"

    fun needsLegacyPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED

    fun displayPath(folder: String) = "Pictures/$ROOT/$folder"

    fun save(ctx: Context, folder: String, name: String, mime: String, write: (OutputStream) -> Unit) {
        val safeFolder = folder.replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifBlank { "صور" }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val isImage = mime == "image/jpeg" || mime == "image/png" || mime == "image/webp"
            val collection = if (isImage) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val base = if (isImage) Environment.DIRECTORY_PICTURES else Environment.DIRECTORY_DOWNLOADS
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$base/$ROOT/$safeFolder")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = ctx.contentResolver
            val uri = resolver.insert(collection, values) ?: throw IOException("MediaStore insert failed")
            try {
                val out = resolver.openOutputStream(uri) ?: throw IOException("Cannot open output")
                out.use(write)
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (t: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw t
            }
        } else {
            @Suppress("DEPRECATION")
            val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            val dir = File(root, "$ROOT/$safeFolder").apply { mkdirs() }
            var f = File(dir, name)
            var i = 2
            while (f.exists()) {
                f = File(dir, name.substringBeforeLast('.') + " ($i)." + name.substringAfterLast('.'))
                i++
            }
            f.outputStream().use(write)
            MediaScannerConnection.scanFile(ctx, arrayOf(f.absolutePath), arrayOf(mime), null)
        }
    }
}
