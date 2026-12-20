package com.naru.scanner.data

import android.content.Context
import android.net.Uri
import com.naru.scanner.settings.Prefs
import com.naru.scanner.util.copyUriToFile
import com.naru.scanner.util.displayName
import com.naru.scanner.util.stripPdf
import java.io.File

/** مكتبة المستندات: كل ملفات PDF بتاعة المستخدم جوه مساحة التطبيق. */
object Library {

    fun dir(ctx: Context): File = File(ctx.filesDir, "documents").also { it.mkdirs() }

    fun workDir(ctx: Context): File = File(ctx.cacheDir, "work").also { it.mkdirs() }

    fun list(ctx: Context): List<File> =
        dir(ctx).listFiles()
            ?.filter { it.isFile && it.name.endsWith(".pdf", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    fun sanitize(name: String): String {
        val n = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trimEnd('.')
        return (if (n.length > 90) n.take(90).trim() else n).ifBlank { if (Prefs.isArabic) "مستند" else "Document" }
    }

    /** اسم ملف جديد مش مستخدم في المكتبة. */
    fun newFile(ctx: Context, baseName: String, dir: File = dir(ctx), ext: String = "pdf"): File {
        val base = sanitize(stripPdf(baseName))
        var f = File(dir, "$base.$ext")
        var i = 2
        while (f.exists()) {
            f = File(dir, "$base ($i).$ext")
            i++
        }
        return f
    }

    fun rename(ctx: Context, file: File, newName: String): File? {
        val clean = sanitize(stripPdf(newName))
        if (clean == stripPdf(file.name)) return file
        val target = newFile(ctx, clean, file.parentFile ?: dir(ctx))
        return if (file.renameTo(target)) target else null
    }

    /** ينسخ PDF من الجهاز للمكتبة. */
    fun importUri(ctx: Context, uri: Uri): File {
        val name = ctx.displayName(uri)?.let { stripPdf(it) } ?: if (Prefs.isArabic) "مستند" else "Document"
        val f = newFile(ctx, name)
        try {
            ctx.copyUriToFile(uri, f)
        } catch (t: Throwable) {
            f.delete()
            throw t
        }
        return f
    }

    /** ينسخ PDF من الجهاز لمكان مؤقت (للأدوات، من غير ما يتضاف للمكتبة). */
    fun pickToWork(ctx: Context, uri: Uri): File {
        val dir = File(workDir(ctx), "picked").also { it.mkdirs() }
        val name = ctx.displayName(uri)?.let { stripPdf(it) } ?: "file"
        val f = newFile(ctx, name, dir)
        ctx.copyUriToFile(uri, f)
        return f
    }

    fun isInLibrary(ctx: Context, file: File): Boolean =
        file.parentFile?.absolutePath == dir(ctx).absolutePath

    /** يستبدل target بـ src (بعد ما الحفظ يخلص بنجاح). */
    fun replace(src: File, target: File) {
        if (!src.renameTo(target)) {
            src.copyTo(target, overwrite = true)
            src.delete()
        }
    }
}
