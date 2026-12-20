package com.naru.scanner.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.naru.scanner.settings.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File

/**
 * فولدر "Naru Scanner" في Documents: كل ملف في المكتبة بيتنسخ هناك تلقائي،
 * وأي تعديل أو تغيير اسم أو حذف بيتطبّق على النسخة دي كمان.
 */
object PublicFolder {
    const val NAME = "Naru Scanner"
    val displayPath = "Documents/$NAME"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    fun needsLegacyPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED

    /** بيتنادى بعد أي تغيير في المكتبة. */
    fun syncAsync(ctx: Context) {
        if (!Prefs.saveToFolder) return
        val app = ctx.applicationContext
        scope.launch { runCatching { sync(app) } }
    }

    private fun mapFile(ctx: Context) = File(ctx.filesDir, "public_mirror.json")

    private fun loadMap(ctx: Context): JSONObject =
        runCatching { JSONObject(mapFile(ctx).readText()) }.getOrDefault(JSONObject())

    private fun saveMap(ctx: Context, m: JSONObject) {
        runCatching { mapFile(ctx).writeText(m.toString()) }
    }

    suspend fun sync(ctx: Context) = mutex.withLock {
        if (!Prefs.saveToFolder || needsLegacyPermission(ctx)) return@withLock
        val map = loadMap(ctx)
        val files = Library.list(ctx).associateBy { it.name }

        // ملفات اتمسحت أو اتغيّر اسمها → نمسح نسختها
        val gone = map.keys().asSequence().toList().filter { it !in files }
        for (name in gone) {
            val e = map.optJSONObject(name)
            if (e != null) runCatching { remove(ctx, e.optString("ref")) }
            map.remove(name)
        }
        // ملفات جديدة أو اتعدّلت
        for ((name, f) in files) {
            val e = map.optJSONObject(name)
            val stamp = f.lastModified() + f.length()
            if (e != null && e.optLong("stamp") == stamp && exists(ctx, e.optString("ref"))) continue
            val ref = runCatching { write(ctx, f, e?.optString("ref")) }.getOrNull() ?: continue
            map.put(name, JSONObject().put("ref", ref).put("stamp", stamp))
        }
        saveMap(ctx, map)
    }

    private fun exists(ctx: Context, ref: String): Boolean {
        if (ref.isEmpty()) return false
        return if (ref.startsWith("content://")) {
            runCatching {
                ctx.contentResolver.query(Uri.parse(ref), arrayOf(MediaStore.MediaColumns._ID), null, null, null)
                    ?.use { it.count > 0 } ?: false
            }.getOrDefault(false)
        } else File(ref).exists()
    }

    /** بيكتب الملف (أو يحدّث النسخة القديمة) وبيرجع مرجعها. */
    private fun write(ctx: Context, f: File, oldRef: String?): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = ctx.contentResolver
            if (oldRef != null && oldRef.startsWith("content://") && exists(ctx, oldRef)) {
                val uri = Uri.parse(oldRef)
                val out = resolver.openOutputStream(uri, "wt")
                if (out != null) {
                    out.use { o -> f.inputStream().use { it.copyTo(o) } }
                    return oldRef
                }
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/" + NAME)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values) ?: return null
            try {
                val out = resolver.openOutputStream(uri) ?: throw IllegalStateException("no stream")
                out.use { o -> f.inputStream().use { it.copyTo(o) } }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (t: Throwable) {
                runCatching { resolver.delete(uri, null, null) }
                throw t
            }
            return ContentUris.withAppendedId(collection, ContentUris.parseId(uri)).toString()
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), NAME)
            dir.mkdirs()
            val target = File(dir, f.name)
            if (oldRef != null && oldRef != target.absolutePath) File(oldRef).delete()
            f.copyTo(target, overwrite = true)
            MediaScannerConnection.scanFile(ctx, arrayOf(target.absolutePath), arrayOf("application/pdf"), null)
            return target.absolutePath
        }
    }

    private fun remove(ctx: Context, ref: String) {
        if (ref.startsWith("content://")) ctx.contentResolver.delete(Uri.parse(ref), null, null)
        else if (ref.isNotEmpty()) File(ref).delete()
    }
}
