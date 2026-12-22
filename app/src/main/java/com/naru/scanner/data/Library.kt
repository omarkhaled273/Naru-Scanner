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
        if (!file.renameTo(target)) return null
        FileMeta.move(file.name, target.name)
        Drafts.sourceMoved(ctx, file, target)
        return target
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

    private fun openedDir(ctx: Context): File = File(ctx.cacheDir, "opened").also { it.mkdirs() }

    /**
     * ملف PDF اتفتح من تطبيق تاني: بيتعرض من نسخة مؤقتة (مش في المكتبة ولا فولدر Naru Scanner).
     * لو المستخدم عدّل وحفظ، الناتج بس هو اللي بيتحفظ في المكتبة.
     */
    fun openExternal(ctx: Context, uri: Uri): File {
        val name = sanitize(ctx.displayName(uri)?.let { stripPdf(it) } ?: if (Prefs.isArabic) "مستند" else "Document")
        val sub = File(openedDir(ctx), Integer.toHexString(uri.toString().hashCode())).also { it.mkdirs() }
        val f = File(sub, "$name.pdf")
        val tmp = File(sub, ".tmp" + System.nanoTime())
        try {
            ctx.copyUriToFile(uri, tmp)
            replace(tmp, f)
        } finally {
            if (tmp.exists()) tmp.delete()
        }
        return f
    }

    /** الملف ده نسخة مؤقتة لملف من برّه (أو نسخة متفكّة للعرض بس). */
    fun isExternal(ctx: Context, file: File): Boolean =
        file.absolutePath.startsWith(ctx.cacheDir.absolutePath + File.separator) ||
            file.absolutePath.startsWith(Drafts.root(ctx).absolutePath + File.separator)

    /** نسخ متفكّة الباسورد للعرض بس. */
    fun viewOnlyDir(ctx: Context): File = File(workDir(ctx), "view").also { it.mkdirs() }

    private val viewSources = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** بنفتكر الملف الأصلي (المحمي) لكل نسخة عرض، عشان المشاركة والحفظ يبقوا للأصلي. */
    fun rememberViewSource(view: File, original: File) { viewSources[view.absolutePath] = original.absolutePath }

    /** الملف الأصلي المحمي بتاع نسخة العرض (لو موجود). */
    fun viewSource(view: File): File? = viewSources[view.absolutePath]?.let { File(it) }?.takeIf { it.exists() }

    /** نسخة متفكّة للعرض (من غير ما الملف الأصلي اتفك). */
    fun isViewOnly(ctx: Context, file: File): Boolean =
        file.absolutePath.startsWith(viewOnlyDir(ctx).absolutePath + File.separator)

    /** يمسح النسخ المؤقتة القديمة (اللي اتفتحت من برّه من أكتر من يومين، ونسخ العرض كلها). */
    fun cleanOpened(ctx: Context) {
        runCatching {
            val limit = System.currentTimeMillis() - 2 * 86_400_000L
            openedDir(ctx).listFiles()?.forEach { d -> if (d.lastModified() < limit) d.deleteRecursively() }
            viewOnlyDir(ctx).deleteRecursively()
        }
    }

    /** "حفظ في ملفاتي": ينسخ ملف مؤقت للمكتبة. */
    fun keep(ctx: Context, file: File): File {
        val f = newFile(ctx, stripPdf(file.name))
        file.copyTo(f)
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
