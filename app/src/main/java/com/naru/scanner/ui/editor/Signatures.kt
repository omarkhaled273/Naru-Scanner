package com.naru.scanner.ui.editor

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** توقيع محفوظ: خطوط نسبية جوه صندوق نسبته aspect (عرض/طول)، وسُمك نسبي لعرض الصندوق. */
class SavedSignature(val id: Long, val strokes: List<FloatArray>, val aspect: Float, val color: Int, val strokeRel: Float)

object Signatures {
    val list = mutableStateListOf<SavedSignature>()
    private var loaded = false

    private fun file(ctx: Context) = File(ctx.filesDir, "signatures.json")

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        list.clear()
        runCatching {
            val arr = JSONArray(file(ctx).readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val ss = o.getJSONArray("s")
                val strokes = (0 until ss.length()).map { k ->
                    val a = ss.getJSONArray(k)
                    FloatArray(a.length()) { a.getDouble(it).toFloat() }
                }
                list.add(SavedSignature(o.getLong("id"), strokes, o.getDouble("a").toFloat(), o.getInt("c"), o.getDouble("w").toFloat()))
            }
        }
    }

    private fun persist(ctx: Context) {
        val arr = JSONArray()
        for (s in list) {
            val o = JSONObject()
            o.put("id", s.id)
            o.put("a", s.aspect.toDouble())
            o.put("c", s.color)
            o.put("w", s.strokeRel.toDouble())
            val ss = JSONArray()
            for (st in s.strokes) {
                val a = JSONArray()
                for (v in st) a.put(Math.round(v * 10000.0) / 10000.0)
                ss.put(a)
            }
            o.put("s", ss)
            arr.put(o)
        }
        runCatching { file(ctx).writeText(arr.toString()) }
    }

    fun add(ctx: Context, s: SavedSignature) {
        load(ctx)
        list.add(0, s)
        while (list.size > 8) list.removeAt(list.size - 1)
        persist(ctx)
    }

    fun remove(ctx: Context, id: Long) {
        list.removeAll { it.id == id }
        persist(ctx)
    }
}
