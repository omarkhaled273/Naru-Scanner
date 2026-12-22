package com.naru.scanner.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.PointF
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.naru.scanner.pdf.IdKind
import com.naru.scanner.scan.Quad
import com.naru.scanner.scan.ScanPage
import com.naru.scanner.settings.ScanFilter
import com.naru.scanner.ui.editor.EDoc
import com.naru.scanner.ui.editor.EItem
import com.naru.scanner.ui.editor.EPage
import com.naru.scanner.ui.editor.ItemType
import com.naru.scanner.ui.editor.MarkKind
import com.naru.scanner.ui.editor.ShapeKind
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.IdentityHashMap

enum class DraftKind { SCAN, ID, EDIT }

class Draft(
    val id: String, val dir: File, val kind: DraftKind, val name: String, val pages: Int, val updated: Long, val size: Long, val source: File?,
) {
    val thumb: File get() = File(dir, "thumb.jpg")
}

/**
 * المسودات: شغل ماخلصش (مسح، بطاقة، أو تعديل PDF) محفوظ جوه البرنامج بس.
 * المسح: الصور نفسها بتتنقل هنا (مش بتتنسخ) ومعاها القص والفلتر والترتيب، من غير أي PDF.
 * التعديل: بنحفظ التعديلات لوحدها، والملف الأصلي بيفضل مكانه.
 */
object Drafts {
    /** بيزيد مع أي تغيير عشان الشاشات تتحدث. */
    var version by mutableIntStateOf(0)
        private set

    private const val INFO = "draft.json"

    fun root(ctx: Context): File = File(ctx.noBackupFilesDir, "drafts").also { it.mkdirs() }

    fun newId(): String = "d" + System.currentTimeMillis()

    fun dir(ctx: Context, id: String): File = File(root(ctx), id).also { it.mkdirs() }

    private fun read(dir: File): JSONObject? = runCatching { JSONObject(File(dir, INFO).readText()) }.getOrNull()

    private fun write(dir: File, o: JSONObject) {
        val tmp = File(dir, "$INFO.tmp")
        tmp.writeText(o.toString())
        val f = File(dir, INFO)
        if (!tmp.renameTo(f)) { f.writeText(o.toString()); tmp.delete() }
        version++
    }

    fun list(ctx: Context): List<Draft> = root(ctx).listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { d ->
        val o = read(d) ?: return@mapNotNull null
        val kind = runCatching { DraftKind.valueOf(o.getString("kind")) }.getOrNull() ?: return@mapNotNull null
        Draft(
            d.name, d, kind, o.optString("name"), o.optInt("count"), o.optLong("updated"),
            d.walkTopDown().filter { it.isFile }.sumOf { it.length() }, o.optString("source").takeIf { it.isNotEmpty() }?.let { File(it) },
        )
    }.sortedByDescending { it.updated }

    fun delete(ctx: Context, id: String) {
        File(root(ctx), id).deleteRecursively()
        version++
    }

    fun rename(ctx: Context, id: String, name: String) {
        val d = dir(ctx, id)
        val o = read(d) ?: return
        write(d, o.put("name", Library.sanitize(name)))
    }

    /** الملف الأصلي اتغيّر اسمه: مسودات تعديله تفضل عارفاه. */
    fun sourceMoved(ctx: Context, old: File, new: File) {
        for (d in root(ctx).listFiles().orEmpty()) {
            val o = read(d) ?: continue
            if (o.optString("source") == old.absolutePath) write(d, o.put("source", new.absolutePath))
        }
    }

    private fun move(from: File, to: File) {
        if (from.absolutePath == to.absolutePath || from.renameTo(to)) return
        from.copyTo(to, overwrite = true)
        from.delete()
    }

    private fun saveThumb(dir: File, b: Bitmap?) {
        if (b == null) return
        runCatching { FileOutputStream(File(dir, "thumb.jpg")).use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
    }

    /** بيمسح أي ملف في المسودة مش مستخدم. */
    private fun clean(dir: File, keep: Set<String>) {
        dir.listFiles().orEmpty().forEach { if (it.isFile && it.name !in keep && it.name != INFO && it.name != "thumb.jpg") it.delete() }
    }

    // ───────────────────────── المسح والبطاقة ─────────────────────────

    class ScanState(val name: String, val kind: IdKind?, val scale: Float, val frontMissing: Boolean, val pages: List<ScanPage>, val picked: Boolean = false, val folder: String? = null)

    fun saveScan(ctx: Context, id: String, state: ScanState, thumb: Bitmap?) {
        val dir = dir(ctx, id)
        val arr = JSONArray()
        val keep = HashSet<String>()
        state.pages.forEachIndexed { i, p ->
            if (p.file.parentFile?.absolutePath != dir.absolutePath) {
                val to = File(dir, "p_${System.nanoTime()}_$i.jpg")
                move(p.file, to)
                p.file = to
            }
            keep.add(p.file.name)
            arr.put(
                JSONObject().put("file", p.file.name)
                    .put("quad", JSONArray().also { a -> p.quad.points.forEach { q -> a.put(q.x.toDouble()); a.put(q.y.toDouble()) } })
                    .put("found", p.detected).put("focal", p.focal.toDouble()).put("aspect", p.aspect.toDouble())
                    .put("rot", p.rotation).put("filter", p.filter.name).put("strength", p.strength.toDouble()),
            )
        }
        write(
            dir,
            JSONObject().put("kind", (if (state.kind != null) DraftKind.ID else DraftKind.SCAN).name).put("name", state.name)
                .put("updated", System.currentTimeMillis()).put("count", state.pages.size)
                .put("card", state.kind?.name ?: "").put("scale", state.scale.toDouble()).put("noFront", state.frontMissing)
                .put("picked", state.picked).put("folder", state.folder ?: "").put("pages", arr),
        )
        saveThumb(dir, thumb)
        clean(dir, keep)
        version++
    }

    fun loadScan(ctx: Context, id: String, nextId: () -> Long): ScanState? {
        val dir = dir(ctx, id)
        val o = read(dir) ?: return null
        val arr = o.optJSONArray("pages") ?: return null
        val pages = (0 until arr.length()).mapNotNull { i ->
            val p = arr.getJSONObject(i)
            val f = File(dir, p.getString("file"))
            if (!f.exists()) return@mapNotNull null
            val q = p.getJSONArray("quad")
            fun pt(k: Int) = PointF(q.getDouble(k * 2).toFloat(), q.getDouble(k * 2 + 1).toFloat())
            ScanPage(nextId(), f, Quad(pt(0), pt(1), pt(2), pt(3)), p.optBoolean("found"), p.optDouble("focal", 0.0).toFloat(), p.optDouble("aspect", 0.0).toFloat()).apply {
                rotation = p.optInt("rot")
                filter = runCatching { ScanFilter.valueOf(p.getString("filter")) }.getOrDefault(ScanFilter.ORIGINAL)
                strength = p.optDouble("strength", 0.7).toFloat()
            }
        }
        if (pages.isEmpty()) return null
        return ScanState(
            o.optString("name"), o.optString("card").takeIf { it.isNotEmpty() }?.let { k -> runCatching { IdKind.valueOf(k) }.getOrNull() },
            o.optDouble("scale", 1.0).toFloat(), o.optBoolean("noFront"), pages, o.optBoolean("picked"), o.optString("folder").takeIf { it.isNotEmpty() },
        )
    }

    // ───────────────────────── تعديل PDF ─────────────────────────

    class EditState(val source: File, val doc: EDoc, val nextId: Long, val page: Int)

    /**
     * temporary = الملف مفتوح من برّه (واتساب مثلاً) ومالوش مكان ثابت عندنا: بناخد نسخة منه جوه المسودة.
     */
    fun saveEdit(ctx: Context, id: String, name: String, source: File, temporary: Boolean, doc: EDoc, nextId: Long, page: Int, thumb: Bitmap?) {
        val dir = dir(ctx, id)
        val src = if (!temporary) source else {
            val own = File(File(dir, "src").also { it.mkdirs() }, source.name)
            if (own.absolutePath != source.absolutePath) source.copyTo(own, overwrite = true)
            own
        }
        val keep = HashSet<String>()
        val images = IdentityHashMap<Bitmap, String>()
        val stamp = System.nanoTime()
        fun image(b: Bitmap): String = images.getOrPut(b) {
            val alpha = b.hasAlpha()
            val n = "img_${stamp}_${images.size}." + if (alpha) "png" else "jpg"
            FileOutputStream(File(dir, n)).use { b.compress(if (alpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 94, it) }
            keep.add(n)
            n
        }
        val items = JSONArray()
        for (e in doc.items) items.put(
            JSONObject().put("id", e.id).put("page", e.page).put("type", e.type.name)
                .put("x", e.x.toDouble()).put("y", e.y.toDouble()).put("w", e.w.toDouble()).put("h", e.h.toDouble()).put("rot", e.rot.toDouble())
                .put("color", e.color).put("fill", e.fill).put("stroke", e.stroke.toDouble()).put("opacity", e.opacity.toDouble())
                .put("shape", e.shape.name).put("mark", e.mark.name).put("text", e.text).put("font", e.font).put("size", e.size.toDouble())
                .put("bold", e.bold).put("italic", e.italic).put("align", e.align).put("autoH", e.autoH).put("marker", e.marker)
                .put("strokes", JSONArray().also { a -> e.strokes.forEach { s -> a.put(JSONArray().also { b -> s.forEach { v -> b.put(v.toDouble()) } }) } })
                .put("bitmap", e.bitmap?.let { image(it) } ?: "").put("lock", e.lockRatio)
                .put("comment", e.comment).put("author", e.author).put("date", e.date).put("secure", e.secure),
        )
        val pages = JSONArray()
        for (p in doc.pages) pages.put(JSONObject().put("key", p.key).put("src", p.src).put("rot", p.rot).put("w", p.wPt.toDouble()).put("h", p.hPt.toDouble()))
        write(
            dir,
            JSONObject().put("kind", DraftKind.EDIT.name).put("name", name).put("updated", System.currentTimeMillis()).put("count", doc.pages.size)
                .put("source", src.absolutePath).put("next", nextId).put("page", page).put("pages", pages).put("items", items),
        )
        saveThumb(dir, thumb)
        clean(dir, keep)
        version++
    }

    fun loadEdit(ctx: Context, id: String): EditState? {
        val dir = dir(ctx, id)
        val o = read(dir) ?: return null
        val pa = o.optJSONArray("pages") ?: return null
        val ia = o.optJSONArray("items") ?: JSONArray()
        val pages = (0 until pa.length()).map { i ->
            val p = pa.getJSONObject(i)
            EPage(p.getLong("key"), p.getInt("src"), p.getInt("rot"), p.getDouble("w").toFloat(), p.getDouble("h").toFloat())
        }
        val images = HashMap<String, Bitmap?>()
        val items = (0 until ia.length()).mapNotNull { i ->
            val e = ia.getJSONObject(i)
            fun f(k: String) = e.optDouble(k, 0.0).toFloat()
            val bmp = e.optString("bitmap")
            val b = if (bmp.isEmpty()) null else images.getOrPut(bmp) { BitmapFactory.decodeFile(File(dir, bmp).absolutePath) }
            if (bmp.isNotEmpty() && b == null) return@mapNotNull null
            runCatching {
                val st = e.optJSONArray("strokes") ?: JSONArray()
                EItem(
                    e.getLong("id"), e.getLong("page"), ItemType.valueOf(e.getString("type")), f("x"), f("y"), f("w"), f("h"), f("rot"),
                    color = e.getInt("color"), fill = e.optInt("fill"), stroke = f("stroke"), opacity = f("opacity"),
                    shape = ShapeKind.valueOf(e.getString("shape")), mark = MarkKind.valueOf(e.getString("mark")),
                    text = e.optString("text"), font = e.optString("font"), size = f("size"), bold = e.optBoolean("bold"), italic = e.optBoolean("italic"),
                    align = e.optInt("align", 1), autoH = e.optBoolean("autoH", true), marker = e.optBoolean("marker"),
                    strokes = (0 until st.length()).map { k -> val a = st.getJSONArray(k); FloatArray(a.length()) { j -> a.getDouble(j).toFloat() } },
                    bitmap = b, lockRatio = e.optBoolean("lock"), comment = e.optString("comment"), author = e.optString("author"),
                    date = e.optLong("date"), secure = e.optBoolean("secure"),
                )
            }.getOrNull()
        }
        if (pages.isEmpty()) return null
        return EditState(File(o.optString("source")), EDoc(pages, items), o.optLong("next", 1L), o.optInt("page"))
    }
}
