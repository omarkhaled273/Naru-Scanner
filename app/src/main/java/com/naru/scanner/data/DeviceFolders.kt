package com.naru.scanner.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.naru.scanner.settings.Prefs

class DevicePdf(val uri: Uri, val name: String, val size: Long, val modified: Long, val folder: String)

/** ملفات PDF في فولدرات الموبايل اللي المستخدم اختارها (من غير صلاحية "كل الملفات"). */
object DeviceFolders {
    private const val KEY = "deviceFolders"

    fun saved(ctx: Context): List<Uri> {
        val ok = ctx.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }.toSet()
        return Prefs.getString(KEY, "").split('\n').filter { it.isNotBlank() }.map { Uri.parse(it) }.filter { it in ok }
    }

    fun add(ctx: Context, tree: Uri) {
        runCatching { ctx.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val l = (saved(ctx) + tree).distinct()
        Prefs.putString(KEY, l.joinToString("\n"))
    }

    fun remove(ctx: Context, tree: Uri) {
        Prefs.putString(KEY, saved(ctx).filter { it != tree }.joinToString("\n"))
        runCatching { ctx.contentResolver.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    fun label(tree: Uri): String {
        val id = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrDefault("")
        return id.substringAfterLast('/').substringAfterLast(':').ifBlank { id.ifBlank { "…" } }
    }

    /** كل ملفات PDF جوه الفولدر (والفولدرات اللي جواه). */
    fun scan(ctx: Context, tree: Uri, limit: Int = 3000): List<DevicePdf> {
        val out = ArrayList<DevicePdf>()
        val root = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull() ?: return out
        val queue = ArrayDeque<Pair<String, String>>()
        queue.add(root to label(tree))
        var dirs = 0
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        while (queue.isNotEmpty() && out.size < limit && dirs++ < 800) {
            val (id, folder) = queue.removeFirst()
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
            runCatching {
                ctx.contentResolver.query(children, cols, null, null, null)?.use { c ->
                    while (c.moveToNext() && out.size < limit) {
                        val cid = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        val mime = c.getString(2) ?: ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (!name.startsWith(".")) queue.add(cid to name)
                        } else if (mime == "application/pdf" || name.endsWith(".pdf", true)) {
                            out.add(DevicePdf(DocumentsContract.buildDocumentUriUsingTree(tree, cid), name, c.getLong(3), c.getLong(4), folder))
                        }
                    }
                }
            }
        }
        return out.sortedByDescending { it.modified }
    }
}
