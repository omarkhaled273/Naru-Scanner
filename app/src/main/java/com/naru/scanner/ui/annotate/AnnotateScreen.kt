package com.naru.scanner.ui.annotate

import android.graphics.Bitmap
import com.naru.scanner.i18n.LocalStr
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.TextFields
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.data.Library
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.pdf.ImageLoader
import com.naru.scanner.pdf.PdfOps
import com.naru.scanner.pdf.PdfSession
import com.naru.scanner.pdf.Placement
import com.naru.scanner.pdf.TextBitmap
import com.naru.scanner.ui.common.ConfirmDialog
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
import kotlin.math.roundToInt

private enum class Kind { TEXT, SIGNATURE, IMAGE }

private class Overlay(val id: Long, val page: Int, val bitmap: Bitmap, val kind: Kind, cx: Float, cy: Float, w: Float) {
    var cx by mutableFloatStateOf(cx)
    var cy by mutableFloatStateOf(cy)
    var w by mutableFloatStateOf(w)
}

private class Loaded(val session: PdfSession, val sizes: List<IntArray>)

@Composable
fun AnnotateScreen(nav: NavHostController, file: File) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    val loaded by produceState<Result<Loaded>?>(null, file.absolutePath) {
        value = runCatching {
            val ses = PdfSession.open(file)
            Loaded(ses, ses.allSizes())
        }
    }
    DisposableEffect(loaded) {
        val l = loaded?.getOrNull()
        onDispose { l?.session?.close() }
    }

    var page by remember { mutableIntStateOf(0) }
    val overlays = remember { mutableStateListOf<Overlay>() }
    var selectedId by remember { mutableLongStateOf(-1L) }
    var nextId by remember { mutableLongStateOf(1L) }
    var showText by remember { mutableStateOf(false) }
    var showSign by remember { mutableStateOf(false) }
    var askSave by remember { mutableStateOf(false) }
    var askDiscard by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    val data = loaded?.getOrNull()
    val pageCount = data?.sizes?.size ?: 0
    val pageRatio = data?.sizes?.getOrNull(page)?.let { it[0].toFloat() / it[1].coerceAtLeast(1) } ?: 0.707f

    fun add(bitmap: Bitmap, kind: Kind, w: Float) {
        val o = Overlay(nextId++, page, bitmap, kind, 0.5f, 0.45f, w.coerceIn(0.06f, 0.95f))
        overlays.add(o)
        selectedId = o.id
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch(Dispatchers.Main) {
            val bmp = withContext(Dispatchers.IO) { runCatching { ImageLoader.decode(ctx, uri, 2000) }.getOrNull() }
            if (bmp == null) ctx.toast(s.cantOpenImage) else add(bmp, Kind.IMAGE, 0.5f)
        }
    }

    fun save(overwrite: Boolean) {
        saving = true
        val items = overlays.map {
            Placement(it.page, it.bitmap, it.cx, it.cy, it.w, opaque = it.kind == Kind.IMAGE && !it.bitmap.hasAlpha())
        }
        scope.launch(Dispatchers.Main) {
            val out = if (overwrite) file else Library.newFile(ctx, stripPdf(file.name) + " - " + s.sufEdited)
            val r = withContext(Dispatchers.IO) { runCatching { PdfOps.addOverlays(file, out, items) } }
            saving = false
            if (r.isSuccess) {
                overlays.clear()
                ctx.toast(s.saved)
                PublicFolder.syncAsync(ctx)
                nav.openResult(out)
            } else {
                ctx.toast(s.problemWith(r.exceptionOrNull()?.message ?: ""))
            }
        }
    }

    BackHandler(enabled = overlays.isNotEmpty()) { askDiscard = true }

    Scaffold(
        topBar = {
            NaruTopBar(
                title = s.tEdit,
                subtitle = stripPdf(file.name),
                onBack = { if (overlays.isNotEmpty()) askDiscard = true else nav.popBackStack() },
            ) {
                TextButton(onClick = { askSave = true }, enabled = overlays.isNotEmpty() && !saving) {
                    Text(s.save, fontWeight = FontWeight.Bold)
                }
            }
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        IconButton(onClick = { if (page > 0) { page--; selectedId = -1 } }, enabled = page > 0) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, s.prevPage)
                        }
                        Text(s.pageOf(page + 1, pageCount.coerceAtLeast(1)), style = MaterialTheme.typography.labelLarge)
                        IconButton(onClick = { if (page < pageCount - 1) { page++; selectedId = -1 } }, enabled = page < pageCount - 1) {
                            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, s.nextPage)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        ToolAction(s.text, Icons.Outlined.TextFields, enabled = data != null) { showText = true }
                        ToolAction(s.signature, Icons.Outlined.Gesture, enabled = data != null) { showSign = true }
                        ToolAction(s.image, Icons.Outlined.Image, enabled = data != null) {
                            pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                        ToolAction(s.delete, Icons.Outlined.Delete, enabled = selectedId >= 0, tint = MaterialTheme.colorScheme.error) {
                            overlays.removeAll { it.id == selectedId }
                            selectedId = -1
                        }
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(Color(0xFF1E1E22)), contentAlignment = Alignment.Center) {
            when {
                loaded == null -> CircularProgressIndicator()
                data == null -> EmptyState(s.cantOpen, s.cantOpenLocked)
                else -> BoxWithConstraints(Modifier.fillMaxSize().padding(14.dp), contentAlignment = Alignment.Center) {
                    val density = LocalDensity.current
                    val boxRatio = maxWidth / maxHeight
                    val dw = if (boxRatio > pageRatio) maxHeight * pageRatio else maxWidth
                    val dh = if (boxRatio > pageRatio) maxHeight else maxWidth / pageRatio
                    val dwPx = with(density) { dw.toPx() }
                    val dhPx = with(density) { dh.toPx() }
                    val renderW = dwPx.roundToInt().coerceIn(200, 2000)
                    val bmp by produceState<Bitmap?>(null, page, renderW) {
                        value = null
                        value = data.session.render(page, renderW)
                    }
                    // مساحة الصفحة بإحداثيات من الشمال لليمين عشان الحسابات تبقى مظبوطة
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Box(
                            Modifier
                                .size(dw, dh)
                                .background(Color.White)
                                .pointerInput(page) { detectTapGestures { selectedId = -1 } },
                        ) {
                            val b = bmp
                            if (b != null) {
                                Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                            } else {
                                CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color(0xFFCCCCCC))
                            }
                            overlays.filter { it.page == page }.forEach { o ->
                                key(o.id) {
                                    OverlayView(o, dwPx, dhPx, selected = o.id == selectedId, onSelect = { selectedId = o.id })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showText) {
        TextOverlayDialog(
            onDismiss = { showText = false },
            onAdd = { text, color, bold ->
                showText = false
                val bmp = TextBitmap.render(text, color, 140f, bold)
                // ارتفاع السطر ≈ 5% من طول الصفحة (وبعدين المستخدم يكبّر أو يصغّر بصباعين)
                val hFrac = 0.05f * TextBitmap.lineCount(text)
                val w = (hFrac * bmp.width / bmp.height / pageRatio).coerceAtLeast(0.22f)
                add(bmp, Kind.TEXT, w)
            },
        )
    }
    if (showSign) {
        SignatureDialog(
            onDismiss = { showSign = false },
            onDone = { bmp ->
                showSign = false
                add(bmp, Kind.SIGNATURE, 0.34f)
            },
        )
    }
    if (askSave) {
        AlertDialog(
            onDismissRequest = { askSave = false },
            title = { Text(s.saveChanges) },
            text = { Text(s.saveChangesBody) },
            confirmButton = { TextButton(onClick = { askSave = false; save(false) }) { Text(s.newCopy) } },
            dismissButton = {
                TextButton(onClick = { askSave = false; save(Library.isInLibrary(ctx, file)) }) { Text(s.replaceOriginal) }
            },
        )
    }
    if (askDiscard) {
        ConfirmDialog(
            title = s.discardTitle,
            text = s.discardBody,
            confirm = s.leave,
            destructive = true,
            onConfirm = { askDiscard = false; overlays.clear(); nav.popBackStack() },
            onDismiss = { askDiscard = false },
        )
    }
    if (saving) ProgressDialog(s.saving, null)
}

@Composable
private fun OverlayView(o: Overlay, pageWPx: Float, pageHPx: Float, selected: Boolean, onSelect: () -> Unit) {
    val density = LocalDensity.current
    val wPx = o.w * pageWPx
    val hPx = wPx * o.bitmap.height / o.bitmap.width.coerceAtLeast(1)
    val img = remember(o.bitmap) { o.bitmap.asImageBitmap() }
    Box(
        Modifier
            .offset { IntOffset((o.cx * pageWPx - wPx / 2f).roundToInt(), (o.cy * pageHPx - hPx / 2f).roundToInt()) }
            .size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })
            .then(if (selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)) else Modifier)
            .pointerInput(o.id, pageWPx, pageHPx) {
                detectTransformGestures { _, pan, zoom, _ ->
                    onSelect()
                    o.cx = (o.cx + pan.x / pageWPx).coerceIn(0f, 1f)
                    o.cy = (o.cy + pan.y / pageHPx).coerceIn(0f, 1f)
                    o.w = (o.w * zoom).coerceIn(0.04f, 1.2f)
                }
            }
            .pointerInput(o.id) { detectTapGestures { onSelect() } },
    ) {
        Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
    }
}

@Composable
private fun ToolAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean = true,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    val c = if (enabled) tint else tint.copy(alpha = 0.35f)
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = c)
        Text(label, style = MaterialTheme.typography.labelMedium, color = c)
    }
}
