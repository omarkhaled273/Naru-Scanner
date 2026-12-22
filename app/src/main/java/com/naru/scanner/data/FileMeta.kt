package com.naru.scanner.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * معلومات عن كل ملف (بالاسم): آخر صفحة اتقرت، العلامات المرجعية، والفولدر.
 * بتتخزن في ملف واحد صغير جوه التطبيق.
 */
object FileMeta {
    private var store: File? = null
    private var root = JSONObject()

    /** بيزيد مع أي تغيير عشان الشاشات تتحدث. */
    var version by mutableIntStateOf(0)
        private set

    fun init(ctx: Context) {
        val f = File(ctx.filesDir, "file_meta.json")
        store = f
        root = runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
    }

    private fun files(): JSONObject = root.optJSONObject("files") ?: JSONObject().also { root.put("files", it) }

    private fun entry(name: String): JSONObject? = files().optJSONObject(name)

    @Synchronized
    private fun edit(name: String, block: (JSONObject) -> Unit) {
        val o = entry(name) ?: JSONObject().also { files().put(name, it) }
        block(o)
        if (o.length() == 0) files().remove(name)
        save()
    }

    @Synchronized
    private fun save() {
        val f = store ?: return
        runCatching {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(f)) { f.writeText(root.toString()); tmp.delete() }
        }
        version++
    }

    // ───── القراءة ─────

    class Progress(val page: Int, val pages: Int)

    /** آخر صفحة وقفت عندها (من 0). */
    fun progress(name: String): Progress? = entry(name)?.let { if (it.has("p")) Progress(it.optInt("p"), it.optInt("n")) else null }

    fun setProgress(name: String, page: Int, pages: Int) {
        val c = progress(name)
        if (c != null && c.page == page && c.pages == pages) return
        edit(name) { it.put("p", page).put("n", pages) }
    }

    fun bookmarks(name: String): Set<Int> {
        val a = entry(name)?.optJSONArray("b") ?: return emptySet()
        return (0 until a.length()).map { a.optInt(it) }.toSortedSet()
    }

    fun toggleBookmark(name: String, page: Int): Boolean {
        val s = bookmarks(name).toMutableSet()
        val on = s.add(page)
        if (!on) s.remove(page)
        edit(name) { if (s.isEmpty()) it.remove("b") else it.put("b", JSONArray(s.sorted())) }
        return on
    }

    // ───── الفولدرات ─────

    fun folder(name: String): String? = entry(name)?.optString("f")?.takeIf { it.isNotEmpty() }

    fun folders(): List<String> {
        val a = root.optJSONArray("folders")
        val named = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }
        val used = files().keys().asSequence().mapNotNull { files().optJSONObject(it)?.optString("f")?.takeIf { f -> f.isNotEmpty() } }.toList()
        return (named + used).distinct()
    }

    private fun setFolders(l: List<String>) {
        root.put("folders", JSONArray(l.distinct()))
        save()
    }

    fun addFolder(folder: String) { if (folder.isNotBlank() && folder !in folders()) setFolders(folders() + folder.trim()) }

    fun setFolder(names: List<String>, folder: String?) {
        if (folder != null) addFolder(folder)
        names.forEach { n -> edit(n) { if (folder == null) it.remove("f") else it.put("f", folder) } }
    }

    fun renameFolder(old: String, new: String) {
        val clean = new.trim()
        if (clean.isEmpty() || clean == old) return
        files().keys().asSequence().toList().forEach { n -> if (folder(n) == old) files().optJSONObject(n)?.put("f", clean) }
        setFolders(folders().map { if (it == old) clean else it })
    }

    /** الفولدر بس بيتشال، الملفات بتفضل. */
    fun deleteFolder(folder: String) {
        files().keys().asSequence().toList().forEach { n -> if (folder(n) == folder) files().optJSONObject(n)?.remove("f") }
        setFolders(folders().filter { it != folder })
    }

    // ───── تغيير الأسماء ─────

    @Synchronized
    fun move(old: String, new: String) {
        if (old == new) return
        val e = entry(old) ?: return
        files().remove(old)
        files().put(new, e)
        save()
    }

    @Synchronized
    fun forget(name: String) {
        if (entry(name) == null) return
        files().remove(name)
        save()
    }
}
