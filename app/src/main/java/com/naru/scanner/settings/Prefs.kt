package com.naru.scanner.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import java.util.Locale

enum class Palette { NARU, OCEAN, SAKURA, JADE, VIOLET, GOLD, MIDNIGHT }

enum class DarkMode { SYSTEM, LIGHT, DARK }

enum class Lang { SYSTEM, AR, EN }

enum class ScanFilter { ORIGINAL, ENHANCED, DOCUMENT, GRAY, BW }

enum class DocSort { DATE, NAME, SIZE }

/** إعدادات التطبيق: بتتحفظ تلقائي، وأي تغيير بيظهر في الواجهة على طول. */
object Prefs {
    private lateinit var sp: SharedPreferences

    private val _palette = mutableStateOf(Palette.NARU)
    private val _dark = mutableStateOf(DarkMode.SYSTEM)
    private val _lang = mutableStateOf(Lang.SYSTEM)
    private val _filter = mutableStateOf(ScanFilter.ENHANCED)
    private val _autoCapture = mutableStateOf(true)
    private val _saveToFolder = mutableStateOf(true)
    private val _sort = mutableStateOf(DocSort.DATE)
    private val _grid = mutableStateOf(false)
    private val _author = mutableStateOf("")
    private val _homeList = mutableStateOf(false)
    private val _night = mutableStateOf(false)

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("naru_prefs", Context.MODE_PRIVATE)
        _palette.value = enumOr(sp.getString("palette", null), Palette.NARU)
        _dark.value = enumOr(sp.getString("dark", null), DarkMode.SYSTEM)
        _lang.value = enumOr(sp.getString("lang", null), Lang.SYSTEM)
        _filter.value = enumOr(sp.getString("filter", null), ScanFilter.ENHANCED)
        _autoCapture.value = sp.getBoolean("autoCapture", true)
        _saveToFolder.value = sp.getBoolean("saveToFolder", true)
        _sort.value = enumOr(sp.getString("sort", null), DocSort.DATE)
        _grid.value = sp.getBoolean("grid", false)
        _author.value = sp.getString("author", "") ?: ""
        _homeList.value = sp.getBoolean("homeList", false)
        _night.value = sp.getBoolean("night", false)
    }

    /** قيم صغيرة للمحرر (آخر خط/لون اتستخدم...). */
    fun getString(key: String, def: String): String = if (::sp.isInitialized) sp.getString(key, def) ?: def else def
    fun putString(key: String, v: String) { if (::sp.isInitialized) sp.edit().putString(key, v).apply() }
    fun getFloat(key: String, def: Float): Float = if (::sp.isInitialized) sp.getFloat(key, def) else def
    fun putFloat(key: String, v: Float) { if (::sp.isInitialized) sp.edit().putFloat(key, v).apply() }
    fun getInt(key: String, def: Int): Int = if (::sp.isInitialized) sp.getInt(key, def) else def
    fun putInt(key: String, v: Int) { if (::sp.isInitialized) sp.edit().putInt(key, v).apply() }

    private inline fun <reified T : Enum<T>> enumOr(v: String?, def: T): T =
        runCatching { if (v == null) def else enumValueOf<T>(v) }.getOrDefault(def)

    private fun <T> put(state: MutableState<T>, key: String, v: T) {
        state.value = v
        if (::sp.isInitialized) {
            sp.edit().apply {
                when (v) {
                    is Boolean -> putBoolean(key, v)
                    is Enum<*> -> putString(key, v.name)
                    else -> putString(key, v.toString())
                }
            }.apply()
        }
    }

    var palette: Palette
        get() = _palette.value
        set(v) = put(_palette, "palette", v)

    var darkMode: DarkMode
        get() = _dark.value
        set(v) = put(_dark, "dark", v)

    var lang: Lang
        get() = _lang.value
        set(v) = put(_lang, "lang", v)

    var defaultFilter: ScanFilter
        get() = _filter.value
        set(v) = put(_filter, "filter", v)

    var autoCapture: Boolean
        get() = _autoCapture.value
        set(v) = put(_autoCapture, "autoCapture", v)

    var saveToFolder: Boolean
        get() = _saveToFolder.value
        set(v) = put(_saveToFolder, "saveToFolder", v)

    var sort: DocSort
        get() = _sort.value
        set(v) = put(_sort, "sort", v)

    var grid: Boolean
        get() = _grid.value
        set(v) = put(_grid, "grid", v)

    /** قوة الفلتر اللي المستخدم اختارها آخر مرة (0.7 = العادي). */
    var filterStrength: Float
        get() = getFloat("filterStrength", 0.7f)
        set(v) = putFloat("filterStrength", v)

    /** الأخيرة في الرئيسية: كروت عرضية بدل الشبكة. */
    var homeList: Boolean
        get() = _homeList.value
        set(v) = put(_homeList, "homeList", v)

    /** القراءة الليلية في العارض. */
    var night: Boolean
        get() = _night.value
        set(v) = put(_night, "night", v)

    /** اسم صاحب التعليقات في ملفات PDF. */
    var author: String
        get() = _author.value
        set(v) = put(_author, "author", v)

    /** اللغة الفعلية (لو "النظام" بنشوف لغة الموبايل). */
    val isArabic: Boolean
        get() = when (lang) {
            Lang.AR -> true
            Lang.EN -> false
            Lang.SYSTEM -> Locale.getDefault().language in setOf("ar", "fa", "ur")
        }
}
