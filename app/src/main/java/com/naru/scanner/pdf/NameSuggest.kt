package com.naru.scanner.pdf

import com.naru.scanner.data.Library
import com.naru.scanner.util.normalizeDigits

class Suggestion(val names: List<String>, val folder: String?)

/** اقتراح اسم وفولدر من كلام أول صفحة. */
object NameSuggest {
    private class Kind(val ar: String, val en: String, val folderAr: String, val folderEn: String, vararg val words: String)

    private val kinds = listOf(
        Kind("فاتورة", "Invoice", "فواتير", "Invoices", "فاتورة ضريبية", "فاتورة", "tax invoice", "invoice"),
        Kind("إيصال", "Receipt", "فواتير", "Invoices", "ايصال", "سند قبض", "سند صرف", "receipt", "voucher"),
        Kind("عرض سعر", "Quotation", "عروض أسعار", "Quotations", "عرض سعر", "عرض اسعار", "quotation", "price offer", "quote"),
        Kind("عقد", "Contract", "عقود", "Contracts", "عقد", "اتفاقية", "contract", "agreement"),
        Kind("كشف حساب", "Statement", "بنوك", "Bank", "كشف حساب", "account statement", "bank statement", "statement of account"),
        Kind("أمر شراء", "Purchase order", "مشتريات", "Purchases", "امر شراء", "طلب شراء", "purchase order"),
        Kind("إذن تسليم", "Delivery note", "مشتريات", "Purchases", "اذن تسليم", "سند تسليم", "delivery note"),
        Kind("شهادة", "Certificate", "شهادات", "Certificates", "شهادة", "certificate", "diploma"),
        Kind("جواز سفر", "Passport", "هوية", "ID", "جواز سفر", "passport"),
        Kind("بطاقة", "ID card", "هوية", "ID", "بطاقة الهوية", "بطاقة الرقم القومي", "هوية مقيم", "رخصة قيادة", "identity card", "driving licence", "driving license", "resident identity"),
        Kind("تقرير", "Report", "تقارير", "Reports", "تقرير", "report"),
        Kind("خطاب", "Letter", "خطابات", "Letters", "الموضوع", "خطاب", "subject:"),
        Kind("سيرة ذاتية", "CV", "شغل", "Work", "سيرة ذاتية", "السيرة الذاتية", "curriculum vitae", "resume"),
        Kind("وصفة طبية", "Prescription", "صحة", "Health", "روشتة", "وصفة طبية", "prescription"),
    )

    private val number = Regex("(?:رقم|no\\.?|number|#|№)\\s*[:.\\-]?\\s*([a-z]{0,5}[-/]?\\d[\\w/\\-]{1,14})", RegexOption.IGNORE_CASE)
    private val date = Regex("\\b(\\d{1,2}|20\\d{2})\\s*[/.\\-]\\s*(\\d{1,2})\\s*[/.\\-]\\s*(20\\d{2}|\\d{1,2})\\b")

    /**
     * التصنيف الجاهز المناسب، أو null لو مش متأكدين. أدق من الاقتراح: الكلمة لازم تكون كاملة وفي أول الصفحة،
     * ولو أول نوع ظهر حاجة تانية (عرض سعر، كشف حساب…) مابنصنّفش.
     */
    fun category(page: TextPage): String? {
        val text = PdfText.fold(normalizeDigits(page.text)).take(600)
        if (text.count { it.isLetter() } < 12) return null
        val first = kinds.mapNotNull { k ->
            k.words.mapNotNull { w -> Regex("(?<!\\p{L})(?:و)?(?:ال|لل)?" + Regex.escape(PdfText.fold(w)) + "(?!\\p{L})").find(text)?.range?.first }.minOrNull()?.let { it to k }
        }.minByOrNull { it.first }?.second ?: return null
        return com.naru.scanner.data.FileMeta.canonical(first.folderAr).takeIf { it.startsWith("@") }
    }

    fun suggest(page: TextPage, ar: Boolean): Suggestion {
        val lines = page.lines.filter { l -> l.text.count { it.isLetter() } >= 3 }
        if (lines.isEmpty()) return Suggestion(emptyList(), null)
        val plain = normalizeDigits(page.text)
        val folded = PdfText.fold(plain)
        // أول نوع يظهر في الصفحة (الأقرب لفوق)
        val kind = kinds.mapNotNull { k ->
            k.words.map { folded.indexOf(PdfText.fold(it)) }.filter { it >= 0 }.minOrNull()?.let { it to k }
        }.minByOrNull { it.first }?.takeIf { it.first < 700 }?.second
        val no = number.find(plain)?.groupValues?.get(1)?.trim('-', '/')
        val dt = date.find(plain)?.let { m ->
            val (a, b, c) = m.destructured
            val y = if (a.length == 4) a else if (c.length == 4) c else return@let null
            val d = if (a.length == 4) c else a
            val mm = b.padStart(2, '0')
            val dd = d.padStart(2, '0')
            // بالنقط في العربي عشان التاريخ يتعرض بترتيبه الصح جنب كلام عربي
            if ((b.toIntOrNull() ?: 0) !in 1..12) null else if (ar) "$dd.$mm.$y" else "$y-$mm-$dd"
        }
        // العنوان: أكبر سطر في أول الصفحة
        val top = lines.take(14)
        val title = top.maxByOrNull { l -> l.h * (if (l.text.length in 4..60) 1f else 0.5f) }?.text?.let { clean(it) }
        val first = clean(top.first().text)
        val label = kind?.let { if (ar) it.ar else it.en }
        val out = LinkedHashSet<String>()
        if (label != null) {
            out.add(listOfNotNull(label, no, dt).joinToString(" "))
            if (title != null && !PdfText.fold(title).startsWith(PdfText.fold(label))) out.add(listOfNotNull(label, title, dt).joinToString(" - "))
        }
        if (title != null) out.add(listOfNotNull(title, dt).joinToString(" "))
        if (first.length >= 4) out.add(first)
        return Suggestion(
            out.map { Library.sanitize(it.replace('/', '-')).take(70).trim() }.filter { it.length >= 3 }.distinct().take(4),
            kind?.let { if (ar) it.folderAr else it.folderEn },
        )
    }

    private fun clean(s: String): String {
        val t = s.replace(Regex("[\\p{So}|_=~*•·]+"), " ").replace(Regex("\\s+"), " ").trim(' ', ':', '-', '.', '،', ',')
        if (t.length <= 55) return t
        return t.take(55).substringBeforeLast(' ')
    }
}
