// أيقونات اللف لازم ماتتعكسش في العربي (اتجاه اللف ثابت)
@file:Suppress("DEPRECATION")

package com.naru.scanner.ui.organize

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.RotateLeft
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.data.Library
import com.naru.scanner.pdf.PageEntry
import com.naru.scanner.pdf.PdfOps
import com.naru.scanner.pdf.PdfSession
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.ui.openResult
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** صفحة في شاشة الترتيب: رقمها الأصلي + اللفة الإضافية. */
private class Item(val src: Int) {
    var rotate by mutableStateOf(0)
}

@Composable
fun OrganizeScreen(nav: NavHostController, file: File) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val session by produceState<Result<PdfSession>?>(null, file.absolutePath) {
        value = runCatching { PdfSession.open(file) }
    }
    DisposableEffect(session) {
        val s = session?.getOrNull()
        onDispose { s?.close() }
    }
    val items = remember { mutableStateListOf<Item>() }
    val selected = remember { mutableStateListOf<Int>() } // src
    var saving by remember { mutableStateOf(false) }
    var askSave by remember { mutableStateOf(false) }

    val s = session?.getOrNull()
    LaunchedEffect(s) {
        if (s != null && items.isEmpty()) items.addAll((0 until s.pageCount).map { Item(it) })
    }

    fun rotateSel(d: Int) = items.filter { it.src in selected }.forEach { it.rotate = PdfOps.norm(it.rotate + d) }
    fun deleteSel() {
        items.removeAll { it.src in selected }
        selected.clear()
    }
    fun moveSel(dir: Int) {
        if (dir < 0) {
            for (i in 1 until items.size) {
                if (items[i].src in selected && items[i - 1].src !in selected) {
                    val t = items[i]; items[i] = items[i - 1]; items[i - 1] = t
                }
            }
        } else {
            for (i in items.size - 2 downTo 0) {
                if (items[i].src in selected && items[i + 1].src !in selected) {
                    val t = items[i]; items[i] = items[i + 1]; items[i + 1] = t
                }
            }
        }
    }

    fun save(entries: List<PageEntry>, overwrite: Boolean, suffix: String) {
        if (entries.isEmpty()) { ctx.toast("لازم تسيب صفحة واحدة على الأقل"); return }
        saving = true
        scope.launch {
            val out = if (overwrite) file else Library.newFile(ctx, stripPdf(file.name) + " - " + suffix)
            val r = withContext(Dispatchers.IO) { runCatching { PdfOps.organize(file, null, out, entries) } }
            saving = false
            if (r.isSuccess) {
                ctx.toast("اتحفظ")
                nav.openResult(out)
            } else {
                ctx.toast("حصلت مشكلة: ${r.exceptionOrNull()?.message ?: ""}")
            }
        }
    }

    Scaffold(
        topBar = {
            NaruTopBar(
                title = "ترتيب الصفحات",
                subtitle = if (selected.isEmpty()) "${items.size} صفحة • دوس على صفحة عشان تحددها" else "محدد ${selected.size}",
                onBack = { nav.popBackStack() },
            ) {
                IconButton(onClick = {
                    if (selected.size == items.size) selected.clear()
                    else { selected.clear(); selected.addAll(items.map { it.src }) }
                }) { Icon(Icons.Outlined.SelectAll, "تحديد الكل") }
                TextButton(onClick = { askSave = true }, enabled = items.isNotEmpty() && !saving) {
                    Text("حفظ", fontWeight = FontWeight.Bold)
                }
            }
        },
        bottomBar = {
            if (selected.isNotEmpty()) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        BarAction("لف شمال", Icons.Outlined.RotateLeft) { rotateSel(-90) }
                        BarAction("لف يمين", Icons.Outlined.RotateRight) { rotateSel(90) }
                        BarAction("قبل", Icons.AutoMirrored.Filled.ArrowBack) { moveSel(-1) }
                        BarAction("بعد", Icons.AutoMirrored.Filled.ArrowForward) { moveSel(1) }
                        BarAction("استخراج", Icons.Outlined.ContentCut) {
                            save(items.filter { it.src in selected }.map { PageEntry(it.src, it.rotate) }, false, "صفحات مختارة")
                        }
                        BarAction("حذف", Icons.Outlined.Delete, MaterialTheme.colorScheme.error) { deleteSel() }
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                session == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                s == null -> Box(Modifier.align(Alignment.Center)) {
                    EmptyState("مقدرتش أفتح الملف", "لو الملف محمي بكلمة سر، شيلها الأول من أداة «إزالة كلمة السر».")
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(108.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(items, key = { _, it -> it.src }) { index, item ->
                        PageTile(
                            session = s,
                            item = item,
                            position = index + 1,
                            selected = item.src in selected,
                            onClick = { if (item.src in selected) selected.remove(item.src) else selected.add(item.src) },
                        )
                    }
                }
            }
        }
    }

    if (askSave) {
        AlertDialog(
            onDismissRequest = { askSave = false },
            title = { Text("حفظ التعديلات") },
            text = { Text("تحب تحفظ نسخة جديدة ولا تستبدل الملف الأصلي؟") },
            confirmButton = {
                TextButton(onClick = {
                    askSave = false
                    save(items.map { PageEntry(it.src, it.rotate) }, false, "مرتب")
                }) { Text("نسخة جديدة") }
            },
            dismissButton = {
                TextButton(onClick = {
                    askSave = false
                    save(items.map { PageEntry(it.src, it.rotate) }, Library.isInLibrary(ctx, file), "مرتب")
                }) { Text("استبدال الأصلي") }
            },
        )
    }
    if (saving) ProgressDialog("بحفظ…", null)
}

@Composable
private fun PageTile(session: PdfSession, item: Item, position: Int, selected: Boolean, onClick: () -> Unit) {
    val bmp by produceState<android.graphics.Bitmap?>(null, item.src) {
        value = session.render(item.src, 300)
    }
    val border = if (selected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f)
                .clip(RoundedCornerShape(10.dp))
                .border(border, RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(onClick = onClick)
                .padding(6.dp),
            contentAlignment = Alignment.Center,
        ) {
            val b = bmp
            if (b != null) {
                Image(
                    b.asImageBitmap(), null,
                    Modifier.fillMaxSize().rotate(item.rotate.toFloat()),
                    contentScale = ContentScale.Fit,
                )
            } else {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
            if (selected) {
                Icon(
                    Icons.Outlined.CheckCircle, null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopStart).background(Color.White, CircleShape),
                )
            }
        }
        Text(
            if (position != item.src + 1) "$position  (كانت ${item.src + 1})" else "$position",
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun BarAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = tint)
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
    }
}
