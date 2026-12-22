package com.naru.scanner.data

import android.content.Context
import com.naru.scanner.util.stripPdf
import java.io.File

class TrashItem(val file: File, val name: String, val deletedAt: Long) {
    fun daysLeft(now: Long = System.currentTimeMillis()): Int =
        (Trash.KEEP_DAYS - (now - deletedAt) / 86_400_000L).toInt().coerceAtLeast(0)
}

/** سلة المحذوفات: الملف بيفضل فيها 30 يوم وبعدين يتمسح لوحده. (برّه المكتبة، فنسخته في Documents بتتشال على طول) */
object Trash {
    const val KEEP_DAYS = 30L

    private fun dir(ctx: Context) = File(ctx.filesDir, "trash").also { it.mkdirs() }

    fun put(ctx: Context, f: File): Boolean {
        val t = System.currentTimeMillis()
        var target = File(dir(ctx), "$t~" + f.name)
        var i = 1
        while (target.exists()) target = File(dir(ctx), "${t + i++}~" + f.name)
        val ok = f.renameTo(target) || runCatching { f.copyTo(target); f.delete() }.getOrDefault(false)
        return ok
    }

    fun list(ctx: Context): List<TrashItem> = dir(ctx).listFiles().orEmpty().mapNotNull { f ->
        val at = f.name.substringBefore('~', "").toLongOrNull() ?: return@mapNotNull null
        TrashItem(f, f.name.substringAfter('~'), at)
    }.sortedByDescending { it.deletedAt }

    fun restore(ctx: Context, item: TrashItem): File? {
        val out = Library.newFile(ctx, stripPdf(item.name))
        val ok = item.file.renameTo(out) || runCatching { item.file.copyTo(out); item.file.delete() }.getOrDefault(false)
        if (ok) FileMeta.move(item.name, out.name)
        return if (ok) out else null
    }

    fun delete(item: TrashItem) {
        item.file.delete()
        FileMeta.forget(item.name)
    }

    fun empty(ctx: Context) = list(ctx).forEach { delete(it) }

    /** بيمسح اللي عدّى عليه 30 يوم. */
    fun purge(ctx: Context) {
        runCatching { list(ctx).filter { it.daysLeft() <= 0 }.forEach { delete(it) } }
    }
}
