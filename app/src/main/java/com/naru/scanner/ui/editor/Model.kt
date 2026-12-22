package com.naru.scanner.ui.editor

import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.naru.scanner.fonts.FontRegistry
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

enum class ItemType { TEXT, SIGN, PEN, SHAPE, MARK, NOTE, IMAGE, WHITEOUT }

enum class ShapeKind { RECT, ROUND, ELLIPSE, LINE, ARROW, CHECK, CROSS }

enum class MarkKind { HIGHLIGHT, UNDERLINE, STRIKE }

/**
 * عنصر على صفحة. كل المقاسات بالـ points (1/72 بوصة) بإحداثيات الصفحة زي ما بتتعرض
 * (من فوق-شمال، y لتحت). الخط والسهم: (x,y) البداية و(w,h) الإزاحة (ممكن تبقى سالبة).
 * الملاحظة: (x,y) مكان الأيقونة.
 */
data class EItem(
    val id: Long,
    val page: Long,
    val type: ItemType,
    val x: Float,
    val y: Float,
    val w: Float = 0f,
    val h: Float = 0f,
    val rot: Float = 0f,
    val color: Int = 0xFF111111.toInt(),
    val fill: Int = 0,
    val stroke: Float = 2f,
    val opacity: Float = 1f,
    val shape: ShapeKind = ShapeKind.RECT,
    val mark: MarkKind = MarkKind.HIGHLIGHT,
    val text: String = "",
    val font: String = FontRegistry.DEFAULT,
    val size: Float = 14f,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val align: Int = 1,
    val autoH: Boolean = true,
    val strokes: List<FloatArray> = emptyList(),
    val marker: Boolean = false,
    val bitmap: Bitmap? = null,
    val lockRatio: Boolean = false,
    val comment: String = "",
    val author: String = "",
    val date: Long = 0L,
    /** تغطية: true = إخفاء نهائي (الكلام اللي تحت بيتشال من الملف نفسه). */
    val secure: Boolean = false,
) {
    val isLine: Boolean get() = type == ItemType.SHAPE && (shape == ShapeKind.LINE || shape == ShapeKind.ARROW)
    val isBox: Boolean get() = !isLine && type != ItemType.NOTE
    val rotatable: Boolean get() = isBox
    val cx: Float get() = x + w / 2f
    val cy: Float get() = y + h / 2f

    /** الأركان الأربعة بعد اللف (TL, TR, BR, BL). */
    fun corners(): List<FloatArray> {
        val pts = listOf(floatArrayOf(x, y), floatArrayOf(x + w, y), floatArrayOf(x + w, y + h), floatArrayOf(x, y + h))
        if (rot == 0f) return pts
        return pts.map { rotateAround(it[0], it[1], cx, cy, rot) }
    }

    /** نقطة من إحداثيات الصفحة لإحداثيات العنصر نفسه (قبل اللف). */
    fun toLocal(px: Float, py: Float): FloatArray = if (rot == 0f) floatArrayOf(px, py) else rotateAround(px, py, cx, cy, -rot)

    fun contains(px: Float, py: Float, slop: Float): Boolean {
        return when {
            type == ItemType.NOTE -> abs(px - x) < 12f + slop && abs(py - y) < 12f + slop
            isLine -> distToSegment(px, py, x, y, x + w, y + h) < max(slop, stroke * 2)
            else -> {
                val l = toLocal(px, py)
                l[0] >= min(x, x + w) - slop && l[0] <= max(x, x + w) + slop &&
                    l[1] >= min(y, y + h) - slop && l[1] <= max(y, y + h) + slop
            }
        }
    }
}

/** صفحة في المحرر: src = رقمها في الملف الأصلي (-1 = صفحة فاضية جديدة)، rot = لف إضافي. */
data class EPage(val key: Long, val src: Int, val rot: Int, val wPt: Float, val hPt: Float)

data class EDoc(val pages: List<EPage>, val items: List<EItem>) {
    fun itemsOn(key: Long) = items.filter { it.page == key }
    fun page(key: Long) = pages.firstOrNull { it.key == key }
}

fun rotateAround(px: Float, py: Float, cx: Float, cy: Float, deg: Float): FloatArray {
    val r = Math.toRadians(deg.toDouble())
    val c = cos(r).toFloat()
    val s = sin(r).toFloat()
    val dx = px - cx
    val dy = py - cy
    return floatArrayOf(cx + dx * c - dy * s, cy + dx * s + dy * c)
}

fun distToSegment(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val dx = bx - ax
    val dy = by - ay
    val len2 = dx * dx + dy * dy
    val t = if (len2 < 1e-6f) 0f else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0f, 1f)
    val qx = ax + t * dx
    val qy = ay + t * dy
    return kotlin.math.hypot(px - qx, py - qy)
}

/** المستند + تاريخ التعديلات (تراجع/إعادة). */
class EditorState(initial: EDoc, firstId: Long = 1L, startDirty: Boolean = false) {
    var doc by mutableStateOf(initial)
        private set
    private val undoStack = ArrayDeque<EDoc>()
    private val redoStack = ArrayDeque<EDoc>()
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var dirty by mutableStateOf(startDirty)
        private set
    private var nextId = firstId

    fun newId(): Long = nextId++
    val peekId: Long get() = nextId

    /** نحفظ نسخة قبل أي تغيير (مرة واحدة في بداية كل حركة). */
    fun checkpoint() {
        undoStack.addLast(doc)
        if (undoStack.size > 80) undoStack.removeFirst()
        redoStack.clear()
        sync()
    }

    /** تغيير بيتسجل في التاريخ. */
    fun commit(change: (EDoc) -> EDoc) {
        checkpoint()
        doc = change(doc)
        dirty = true
    }

    /** تغيير أثناء السحب (من غير ما يتسجل، لازم checkpoint قبلها). */
    fun live(change: (EDoc) -> EDoc) {
        doc = change(doc)
        dirty = true
    }

    fun updateItem(id: Long, record: Boolean = true, f: (EItem) -> EItem) {
        val change = { d: EDoc -> d.copy(items = d.items.map { if (it.id == id) f(it) else it }) }
        if (record) commit(change) else live(change)
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(doc)
        doc = prev
        dirty = true
        sync()
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(doc)
        doc = next
        dirty = true
        sync()
    }

    fun markSaved() { dirty = false }

    private fun sync() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }
}
