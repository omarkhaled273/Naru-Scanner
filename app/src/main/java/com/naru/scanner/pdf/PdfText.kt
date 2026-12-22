package com.naru.scanner.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.StringWriter
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * سطر كلام على الصفحة: النص بالترتيب الصح للقراءة + مكان كل حرف
 * (x0/x1 بالـ points من شمال الصفحة زي ما بتتعرض، و y من فوق).
 */
class TextLine(val text: String, val x0: FloatArray, val x1: FloatArray, val y: Float, val h: Float, val located: Boolean = true) {
    val left: Float get() = x0.minOrNull() ?: 0f
    val right: Float get() = x1.maxOrNull() ?: 0f
}

class TextPage(val lines: List<TextLine>, val ocr: Boolean = false) {
    val text: String get() = lines.joinToString("\n") { it.text }

    /** عدد الحروف الحقيقية (من غير مسافات ورموز). */
    val letters: Int get() = lines.sumOf { l -> l.text.count { it.isLetterOrDigit() } }
}

/** نتيجة بحث: صفحة + مستطيلات التظليل (x, y, w, h بالـ points). */
class TextHit(val page: Int, val rects: List<FloatArray>)

/** كلمة ومكانها (للطبقة الشفافة). */
class TextWord(val text: String, val x: Float, val y: Float, val w: Float, val h: Float)

/** قراءة كلام الـ PDF بمكانه، مع ترتيب العربي صح. */
object PdfText {

    /** قطعة مرسومة (حرف أو أكتر) زي ما هي على الصفحة. */
    class Glyph(val s: String, val x0: Float, val x1: Float, val base: Float, val h: Float)

    private class Collector : PDFTextStripper() {
        val glyphs = ArrayList<TextPosition>()

        // بناخد الحروف بس (بعد ما المكتبة تشيل المتكرر وتركّب التشكيل)، والترتيب بنعمله إحنا
        override fun writePage() {
            for (a in charactersByArticle) glyphs.addAll(a)
        }
    }

    fun isRtl(c: Char): Boolean = c in '\u0590'..'\u08FF' && !isArabicDigit(c) && c != '،' && c != '؛' ||
        c in '\uFB1D'..'\uFDFF' || c in '\uFE70'..'\uFEFC'

    private fun isArabicDigit(c: Char) = c in '٠'..'٩' || c in '۰'..'۹' || c == '٫' || c == '٬' || c == '٪'

    private fun isDigit(c: Char) = c in '0'..'9' || isArabicDigit(c)

    private fun mirror(c: Char): Char = when (c) {
        '(' -> ')'; ')' -> '('; '[' -> ']'; ']' -> '['; '{' -> '}'; '}' -> '{'
        '<' -> '>'; '>' -> '<'; '«' -> '»'; '»' -> '«'
        else -> c
    }

    /** كلام صفحة واحدة من طبقة النص اللي جوه الملف. */
    fun page(doc: PDDocument, index: Int): TextPage {
        val c = Collector()
        c.startPage = index + 1
        c.endPage = index + 1
        c.suppressDuplicateOverlappingText = true
        c.writeText(doc, StringWriter())
        val rot = ((doc.getPage(index).rotation % 360) + 360) % 360
        val lines = ArrayList<TextLine>()
        c.glyphs.groupBy { it.dir.toInt() }.toList().sortedByDescending { it.second.size }.forEach { (dir, list) ->
            val gl = list.mapNotNull { t ->
                val u = t.unicode ?: return@mapNotNull null
                val clean = Normalizer.normalize(u, Normalizer.Form.NFKC).filter { it >= ' ' && it != '\uFFFD' }
                    .let { c -> if (c.length > 1 && !c[0].isLetter()) c.filterIndexed { i, ch -> i == 0 || Character.getType(ch) != Character.NON_SPACING_MARK.toInt() } else c }
                if (clean.isEmpty()) return@mapNotNull null
                val x = t.xDirAdj
                val w = t.widthDirAdj
                val size = max(t.fontSizeInPt, 1f).coerceAtMost(400f)
                Glyph(clean, min(x, x + w), max(x, x + w), t.yDirAdj, size)
            }
            lines.addAll(lines(gl, located = dir == rot))
        }
        return TextPage(lines)
    }

    /** يجمّع الحروف في سطور (من فوق لتحت) ويرتّب كل سطر ترتيب القراءة. */
    fun lines(glyphs: List<Glyph>, located: Boolean = true): List<TextLine> {
        if (glyphs.isEmpty()) return emptyList()
        class Row(var base: Float, var h: Float) { val g = ArrayList<Glyph>() }
        val rows = ArrayList<Row>()
        for (g in glyphs.sortedBy { it.base }) {
            val r = rows.takeLast(6).lastOrNull { abs(it.base - g.base) < 0.42f * min(it.h, g.h) || (abs(it.base - g.base) < 0.3f * max(it.h, g.h)) }
            if (r == null) rows.add(Row(g.base, g.h).also { it.g.add(g) })
            else { r.g.add(g); if (g.h > r.h) { r.h = g.h; r.base = g.base } }
        }
        rows.sortBy { it.base }
        return rows.mapNotNull { r -> order(r.g, r.base, r.h, located) }
    }

    /** ترتيب السطر: من الشكل المرسوم (شمال ليمين) لترتيب القراءة، مع المسافات بين الكلام. */
    private fun order(src: List<Glyph>, base: Float, h: Float, located: Boolean): TextLine? {
        // التشكيل اللي مرسوم لوحده بيتركّب على الحرف اللي تحته
        val marks = src.filter { g -> g.s.all { Character.getType(it) == Character.NON_SPACING_MARK.toInt() } }
        val body = if (marks.isEmpty()) src.toMutableList() else src.filter { it !in marks }.toMutableList()
        for (m in marks) {
            val c = (m.x0 + m.x1) / 2f
            val i = body.indices.filter { body[it].s.isNotBlank() }.minByOrNull { val b = body[it]; if (c in b.x0..b.x1) 0f else min(abs(c - b.x0), abs(c - b.x1)) } ?: continue
            val b = body[i]
            body[i] = Glyph(b.s + m.s, b.x0, b.x1, b.base, b.h)
        }
        val sorted = body.sortedWith(compareBy({ it.x0 + it.x1 }))
        // مسافات
        val vis = ArrayList<Glyph>(sorted.size + 16)
        for (g in sorted) {
            val p = vis.lastOrNull()
            val blank = g.s.isBlank()
            if (blank && (p == null || p.s == " ")) continue
            if (p != null && !blank && p.s != " ") {
                val gap = g.x0 - p.x1
                if (gap > 0.16f * h) vis.add(Glyph(" ", p.x1, g.x0, base, h))
            }
            vis.add(if (blank) Glyph(" ", g.x0, g.x1, g.base, g.h) else g)
        }
        while (vis.lastOrNull()?.s == " ") vis.removeAt(vis.size - 1)
        if (vis.isEmpty()) return null

        val n = vis.size
        // نوع كل قطعة: 1 = عربي، 2 = لاتيني، 3 = رقم، 0 = رمز أو مسافة
        val kind = IntArray(n) { i ->
            val s = vis[i].s
            when {
                s.any { isRtl(it) } -> 1
                s.any { it.isLetter() } -> 2
                s.any { isDigit(it) } -> 3
                else -> 0
            }
        }
        val ar = (0 until n).sumOf { if (kind[it] == 1) vis[it].s.length else 0 }
        val lat = (0 until n).sumOf { if (kind[it] == 2) vis[it].s.length else 0 }
        val rtl = ar > 0 && ar * 2 >= lat
        // الاتجاه الفعلي: الرقم والفواصل اللي جواه بيتقروا شمال ليمين دايماً
        val dir = IntArray(n) { when (kind[it]) { 1 -> -1; 2, 3 -> 1; else -> 0 } }
        var i = 0
        while (i < n) {
            if (dir[i] != 0) { i++; continue }
            var j = i
            while (j < n && dir[j] == 0) j++
            val a = if (i > 0) dir[i - 1] else 0
            val b = if (j < n) dir[j] else 0
            val hasSpace = (i until j).any { vis[it].s == " " }
            val numbers = i > 0 && j < n && kind[i - 1] == 3 && kind[j] == 3
            val v = when {
                a == b && a != 0 && !(numbers && hasSpace && rtl) -> a
                rtl -> -1
                else -> 1
            }
            for (k in i until j) dir[k] = v
            i = j
        }
        // علامات لازقة في الرقم من غير مسافة ($ - + %) بتفضل معاه
        for (k in 0 until n) if (kind[k] == 0 && vis[k].s.length == 1 && vis[k].s[0] in "%$€£+-#") {
            val c = vis[k].s[0]
            if (k > 0 && kind[k - 1] == 3 && c in "%$€£") dir[k] = 1
            else if (k + 1 < n && kind[k + 1] == 3) dir[k] = if (rtl && c == '%') -1 else 1
        }

        val sb = StringBuilder()
        val xs = ArrayList<Float>()
        val xe = ArrayList<Float>()
        fun put(g: Glyph, r: Boolean) {
            val s = g.s
            val w = (g.x1 - g.x0) / s.length.coerceAtLeast(1)
            for (k in s.indices) {
                sb.append(if (r) mirror(s[k]) else s[k])
                if (r) { xe.add(g.x1 - w * k); xs.add(g.x1 - w * (k + 1)) } else { xs.add(g.x0 + w * k); xe.add(g.x0 + w * (k + 1)) }
            }
        }
        val runs = ArrayList<IntRange>()
        var st = 0
        for (k in 1..n) if (k == n || dir[k] != dir[st]) { runs.add(st until k); st = k }
        val ordered = if (rtl) runs.asReversed() else runs
        for (r in ordered) if (dir[r.first] < 0) for (k in r.reversed()) put(vis[k], true) else for (k in r) put(vis[k], false)

        fixBrackets(sb)
        return TextLine(sb.toString(), xs.toFloatArray(), xe.toFloatArray(), base - h * 0.82f, h * 1.08f, located)
    }

    /** بعض البرامج بتكتب الأقواس معكوسة: لو القفل جه قبل الفتح في السطر كله بنقلبهم. */
    private fun fixBrackets(sb: StringBuilder) {
        for ((o, c) in listOf('(' to ')', '[' to ']', '«' to '»')) {
            val first = sb.indexOfFirst { it == o || it == c }
            if (first < 0) continue
            val last = sb.indexOfLast { it == o || it == c }
            if (sb[first] == c && sb[last] == o) for (i in sb.indices) if (sb[i] == o) sb.setCharAt(i, c) else if (sb[i] == c) sb.setCharAt(i, o)
        }
    }

    /** سطر من كلمات جاهزة (OCR): كل كلمة بمستطيلها وبترتيب القراءة. */
    fun lineOf(words: List<TextWord>): TextLine? {
        if (words.isEmpty()) return null
        val sb = StringBuilder()
        val xs = ArrayList<Float>()
        val xe = ArrayList<Float>()
        words.forEachIndexed { i, w ->
            if (i > 0) {
                val p = words[i - 1]
                sb.append(' ')
                val a = min(p.x + p.w, w.x + w.w)
                val b = max(p.x, w.x)
                xs.add(min(a, b)); xe.add(max(a, b))
            }
            val cw = w.w / w.text.length.coerceAtLeast(1)
            val r = w.text.any { isRtl(it) }
            for (k in w.text.indices) {
                sb.append(w.text[k])
                if (r) { xe.add(w.x + w.w - cw * k); xs.add(w.x + w.w - cw * (k + 1)) } else { xs.add(w.x + cw * k); xe.add(w.x + cw * (k + 1)) }
            }
        }
        val top = words.minOf { it.y }
        val bottom = words.maxOf { it.y + it.h }
        return TextLine(sb.toString(), xs.toFloatArray(), xe.toFloatArray(), top, bottom - top)
    }

    /** كلمات السطر بأماكنها. */
    fun words(l: TextLine): List<TextWord> {
        if (!l.located) return emptyList()
        val out = ArrayList<TextWord>()
        var i = 0
        while (i < l.text.length) {
            if (l.text[i].isWhitespace()) { i++; continue }
            var j = i
            while (j < l.text.length && !l.text[j].isWhitespace()) j++
            var a = Float.MAX_VALUE
            var b = -Float.MAX_VALUE
            for (k in i until j) { a = min(a, l.x0[k]); b = max(b, l.x1[k]) }
            out.add(TextWord(l.text.substring(i, j), a, l.y, b - a, l.h))
            i = j
        }
        return out
    }

    // ───────────────────────── البحث ─────────────────────────

    /** توحيد الحروف عشان البحث يلاقي الكلمة بأي شكل: أ/إ/آ، ة/ه، ى/ي، التشكيل، والأرقام. */
    private fun norm(c: Char): Char? = when (c) {
        'أ', 'إ', 'آ', 'ٱ' -> 'ا'
        'ى', 'ئ', 'ی' -> 'ي'
        'ؤ' -> 'و'
        'ة' -> 'ه'
        'ک' -> 'ك'
        'ـ' -> null
        in '\u064B'..'\u065F', '\u0670' -> null
        in '\u200B'..'\u200F', in '\u202A'..'\u202E', in '\u2066'..'\u2069' -> null
        in '٠'..'٩' -> '0' + (c - '٠')
        in '۰'..'۹' -> '0' + (c - '۰')
        '\u00A0' -> ' '
        else -> c.lowercaseChar()
    }

    fun fold(s: String): String = buildString { for (c in s) norm(c)?.let { append(it) } }

    fun find(pages: List<TextPage?>, query: String): List<TextHit> {
        val q = fold(query).trim().replace(Regex("\\s+"), " ")
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<TextHit>()
        pages.forEachIndexed { pi, p ->
            p?.lines?.forEach { l ->
                val sb = StringBuilder()
                val map = ArrayList<Int>()
                l.text.forEachIndexed { i, c -> norm(c)?.let { sb.append(it); map.add(i) } }
                var from = sb.indexOf(q)
                while (from >= 0) {
                    val a = map[from]
                    val b = map[from + q.length - 1]
                    out.add(TextHit(pi, if (l.located) rects(l, a, b) else emptyList()))
                    from = sb.indexOf(q, from + q.length)
                }
            }
        }
        return out
    }

    private fun rects(l: TextLine, a: Int, b: Int): List<FloatArray> {
        val out = ArrayList<FloatArray>()
        // حروف جنب بعض بتتلم في مستطيل واحد (نص عربي وإنجليزي ممكن يطلعوا مستطيلين)
        for (k in a..b) {
            val x = l.x0[k]
            val e = l.x1[k]
            val m = out.firstOrNull { x <= it[0] + it[2] + 1.5f && e >= it[0] - 1.5f }
            if (m == null) out.add(floatArrayOf(x, l.y, e - x, l.h))
            else { val nx = min(m[0], x); val ne = max(m[0] + m[2], e); m[0] = nx; m[2] = ne - nx }
        }
        return out
    }
}
