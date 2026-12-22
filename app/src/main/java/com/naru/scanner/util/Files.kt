package com.naru.scanner.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.core.content.FileProvider
import com.naru.scanner.i18n.I18n
import com.naru.scanner.settings.Prefs
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

fun Context.toast(msg: String) {
    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}

fun Context.displayName(uri: Uri): String? {
    val fromQuery = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
    return fromQuery ?: uri.lastPathSegment?.substringAfterLast('/')
}

fun Context.copyUriToFile(uri: Uri, dest: File) {
    dest.parentFile?.mkdirs()
    val input = contentResolver.openInputStream(uri) ?: throw IOException("Cannot open $uri")
    input.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
}

fun Context.copyFileToUri(file: File, uri: Uri) {
    val out = contentResolver.openOutputStream(uri, "w") ?: throw IOException("Cannot write $uri")
    out.use { o -> file.inputStream().use { it.copyTo(o) } }
}

fun Context.uriFor(file: File): Uri =
    FileProvider.getUriForFile(this, "$packageName.fileprovider", file)

fun Context.shareFiles(files: List<File>, mime: String = "application/pdf") {
    if (files.isEmpty()) return
    val uris = ArrayList(files.map { uriFor(it) })
    val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uris[0])
        }
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mime
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
    }
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { startActivity(Intent.createChooser(intent, I18n.s.share)) }
        .onFailure { toast(I18n.s.noShareApp) }
}

fun stripPdf(name: String): String =
    if (name.endsWith(".pdf", ignoreCase = true)) name.dropLast(4) else name

fun formatSize(bytes: Long): String {
    val t = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024L * 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
    // في الواجهة العربي الرقم لازم يفضل قبل الوحدة (106 KB مش KB 106)
    return if (Prefs.isArabic) "\u2066$t\u2069" else t
}

private val arabicLatinDigits: Locale = Locale.forLanguageTag("ar-u-nu-latn")

fun formatDate(ms: Long): String =
    SimpleDateFormat("d MMM yyyy • HH:mm", if (Prefs.isArabic) arabicLatinDigits else Locale.ENGLISH).format(Date(ms))

fun timestamp(): String = SimpleDateFormat("yyyy-MM-dd HH-mm", Locale.US).format(Date())

/** تاريخ مقروء لأسماء الملفات (بيتعرض صح في العربي والإنجليزي). */
fun prettyStamp(): String =
    SimpleDateFormat("d MMMM yyyy HH.mm", if (Prefs.isArabic) arabicLatinDigits else Locale.ENGLISH).format(Date())

/** يحوّل الأرقام الهندية (٠١٢...) والفارسية لأرقام إنجليزي. */
fun normalizeDigits(s: String): String = buildString(s.length) {
    for (ch in s) {
        append(
            when (ch) {
                in '٠'..'٩' -> '0' + (ch - '٠')
                in '۰'..'۹' -> '0' + (ch - '۰')
                else -> ch
            }
        )
    }
}

fun toArabicDigits(s: String): String = buildString(s.length) {
    for (ch in s) append(if (ch in '0'..'9') '٠' + (ch - '0') else ch)
}
