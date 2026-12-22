package com.naru.scanner.pdf

import java.io.File

/** كلام آخر كام ملف اتقرا (عشان البحث مايقراش نفس الملف تاني). */
object TextCache {
    private class Entry(val pages: List<TextPage?>, val ocr: Boolean)

    private val map = object : LinkedHashMap<String, Entry>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean = size > 4
    }

    private fun key(f: File) = "${f.absolutePath}|${f.lastModified()}|${f.length()}"

    /** ocr = اتقرا من الصور كمان. */
    @Synchronized
    fun get(f: File, ocr: Boolean): List<TextPage?>? = map[key(f)]?.takeIf { it.ocr || !ocr }?.pages

    @Synchronized
    fun put(f: File, pages: List<TextPage?>, ocr: Boolean) { map[key(f)] = Entry(pages, ocr) }
}
