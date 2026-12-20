package com.naru.scanner.fonts

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.text.font.FontFamily
import androidx.core.content.res.ResourcesCompat
import com.naru.scanner.R
import com.naru.scanner.util.displayName
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * خط متاح للنص والتوقيع.
 * script = شكله يدوي (مناسب للتوقيع المكتوب).
 */
class FontSpec(
    val id: String,
    val name: String,
    val nameAr: String,
    val res: Int = 0,
    val file: File? = null,
    val system: Typeface? = null,
    val script: Boolean = false,
    val arabic: Boolean = true,
) {
    val user: Boolean get() = file != null
    fun label(ar: Boolean) = if (ar) nameAr else name
}

/** كل الخطوط: المدمجة في التطبيق + اللي المستخدم ضافها من الإعدادات. */
object FontRegistry {
    const val DEFAULT = "plex"

    val bundled = listOf(
        FontSpec(DEFAULT, "Naru Sans", "نارو سانس", res = R.font.plex_regular),
        FontSpec("cairo", "Cairo", "Cairo", res = R.font.cairo_family),
        FontSpec("almarai", "Almarai", "Almarai", res = R.font.almarai_family),
        FontSpec("amiri", "Amiri (Naskh)", "أميري (نسخ)", res = R.font.amiri),
        FontSpec("ruqaa", "Aref Ruqaa", "رقعة", res = R.font.aref_ruqaa, script = true),
        FontSpec("kufi", "Reem Kufi", "كوفي", res = R.font.reem_kufi),
        FontSpec("lalezar", "Lalezar", "لاله‌زار (عريض)", res = R.font.lalezar),
        FontSpec("vibes", "Great Vibes", "Great Vibes (توقيع)", res = R.font.great_vibes, script = true, arabic = false),
        FontSpec("dancing", "Dancing Script", "Dancing Script", res = R.font.dancing_script, script = true, arabic = false),
        FontSpec("serif", "Serif", "Serif", system = Typeface.SERIF, arabic = false),
        FontSpec("mono", "Monospace", "Monospace", system = Typeface.MONOSPACE, arabic = false),
    )

    val userFonts = mutableStateListOf<FontSpec>()

    private val cache = ConcurrentHashMap<String, Typeface>()
    private lateinit var app: Context

    fun dir(ctx: Context): File = File(ctx.filesDir, "fonts").also { it.mkdirs() }

    fun init(ctx: Context) {
        app = ctx.applicationContext
        userFonts.clear()
        dir(ctx).listFiles()?.sortedBy { it.lastModified() }?.forEach { f ->
            if (f.extension.lowercase() in setOf("ttf", "otf")) userFonts.add(userSpec(f))
        }
    }

    private fun userSpec(f: File) = FontSpec("file:" + f.name, f.nameWithoutExtension, f.nameWithoutExtension, file = f)

    fun all(): List<FontSpec> = bundled + userFonts

    /** الخطوط المجانية. الباقي (وإضافة خطوط) في Pro. */
    private val free = setOf(DEFAULT, "cairo", "almarai")

    fun usable(id: String): Boolean = id in free || com.naru.scanner.pro.Pro.active

    fun byId(id: String?): FontSpec = all().firstOrNull { it.id == id } ?: bundled[0]

    /** الخط الأساسي (من غير عريض/مائل). */
    fun base(id: String?): Typeface {
        val spec = byId(id)
        cache[spec.id]?.let { return it }
        val tf = runCatching {
            when {
                spec.system != null -> spec.system
                spec.res != 0 -> ResourcesCompat.getFont(app, spec.res)
                spec.file != null -> Typeface.Builder(spec.file).build()
                else -> null
            }
        }.getOrNull() ?: Typeface.DEFAULT
        cache[spec.id] = tf
        return tf
    }

    fun typeface(id: String?, bold: Boolean, italic: Boolean): Typeface {
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        val b = base(id)
        return if (style == Typeface.NORMAL) b else Typeface.create(b, style)
    }

    fun family(id: String?): FontFamily = FontFamily(base(id))

    /** بيضيف خط من ملف TTF/OTF. بيرجع null لو الملف مش خط صالح. */
    fun import(ctx: Context, uri: Uri): FontSpec? {
        val raw = ctx.displayName(uri) ?: "font.ttf"
        val ext = raw.substringAfterLast('.', "ttf").lowercase().let { if (it == "otf") "otf" else "ttf" }
        val clean = raw.substringBeforeLast('.').replace(Regex("[\\\\/:*?\"<>|]"), " ").trim().ifEmpty { "Font" }.take(60)
        var f = File(dir(ctx), "$clean.$ext")
        var n = 2
        while (f.exists()) { f = File(dir(ctx), "$clean ($n).$ext"); n++ }
        val tmp = File(dir(ctx), ".import_" + System.nanoTime())
        try {
            ctx.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } } ?: return null
            if (tmp.length() < 1000) return null
            val tf = runCatching { Typeface.Builder(tmp).build() }.getOrNull() ?: return null
            if (tf == Typeface.DEFAULT) return null
            if (!tmp.renameTo(f)) return null
            val spec = userSpec(f)
            cache[spec.id] = Typeface.Builder(f).build() ?: tf
            userFonts.add(spec)
            return spec
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    fun delete(spec: FontSpec) {
        val f = spec.file ?: return
        cache.remove(spec.id)
        f.delete()
        userFonts.removeAll { it.id == spec.id }
    }
}
