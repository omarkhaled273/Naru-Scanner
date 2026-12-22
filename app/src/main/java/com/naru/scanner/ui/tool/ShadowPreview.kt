package com.naru.scanner.ui.tool

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.naru.scanner.pdf.PdfTools
import com.naru.scanner.scan.Filters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private class Base(val bmp: Bitmap?)

/** أول صفحة ممسوحة في الملف بالفلتر والقوة المختارين، قبل ما ينفّذ. */
@Composable
fun ShadowPreview(file: File, password: String?, o: ToolOptions) {
    val base by produceState<Base?>(null, file.absolutePath, password) {
        value = null
        value = Base(withContext(Dispatchers.IO) { runCatching { PdfTools.scanPreview(file, password, 1000) }.getOrNull() })
    }
    val b = base
    if (b != null && b.bmp == null) return
    val shown by produceState<Bitmap?>(null, b, o.shadow, o.shadowStrength) {
        val src = b?.bmp ?: return@produceState
        value = withContext(Dispatchers.Default) {
            src.copy(Bitmap.Config.ARGB_8888, true)?.also { Filters.apply(it, o.shadow, o.shadowStrength) }
        }
    }
    Box(Modifier.fillMaxWidth().height(230.dp).testTag("shadowPreview"), contentAlignment = Alignment.Center) {
        val x = shown
        if (x == null) CircularProgressIndicator()
        else Image(x.asImageBitmap(), null, Modifier.height(230.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Fit, filterQuality = FilterQuality.High)
    }
}
