package com.naru.scanner.ui.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.naru.scanner.fonts.FontRegistry
import com.naru.scanner.fonts.FontSpec
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.settings.Prefs
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

val InkPalette = listOf(
    0xFF111111, 0xFF5F6368, 0xFFFFFFFF, 0xFFD32F2F, 0xFFF57C00, 0xFFFBC02D,
    0xFF388E3C, 0xFF00897B, 0xFF1E88E5, 0xFF1A237E, 0xFF8E24AA, 0xFFD81B60,
).map { it.toInt() }

val MarkPalette = listOf(
    0xFFFFE600, 0xFF76FF03, 0xFF40C4FF, 0xFFFF80AB, 0xFFFFAB40, 0xFFE040FB, 0xFFD32F2F, 0xFF1E88E5, 0xFF111111,
).map { it.toInt() }

/** صف ألوان. allowNone = فيه اختيار "بدون" (للتعبئة). */
@Composable
fun ColorDots(colors: List<Int>, selected: Int, allowNone: Boolean = false, extra: Int? = null, onPick: (Int) -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (allowNone) {
            val sel = android.graphics.Color.alpha(selected) == 0
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(Color.White)
                    .border(if (sel) 3.dp else 1.dp, if (sel) primary else Color.Gray, CircleShape)
                    .clickable { onPick(0) },
            ) {
                Canvas(Modifier.size(30.dp)) {
                    drawLine(Color(0xFFD32F2F), Offset(size.width * 0.22f, size.height * 0.78f), Offset(size.width * 0.78f, size.height * 0.22f), strokeWidth = 2.5.dp.toPx())
                }
            }
        }
        val all = if (extra != null && extra !in colors) listOf(extra) + colors else colors
        all.forEach { c ->
            val sel = c == selected
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(Color(c))
                    .border(if (sel) 3.dp else 1.dp, if (sel) primary else Color.Gray.copy(alpha = 0.6f), CircleShape)
                    .clickable { onPick(c) },
                contentAlignment = Alignment.Center,
            ) {
                if (sel) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = if (luma(c) > 0.6f) Color.Black else Color.White)
            }
        }
    }
}

fun luma(c: Int): Float {
    val r = android.graphics.Color.red(c) / 255f
    val g = android.graphics.Color.green(c) / 255f
    val b = android.graphics.Color.blue(c) / 255f
    return 0.299f * r + 0.587f * g + 0.114f * b
}

/** شريط تمرير بعنوان وقيمة. */
@Composable
fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: String, onChange: (Float) -> Unit, onDone: () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(78.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Slider(value = value.coerceIn(range), onValueChange = onChange, onValueChangeFinished = onDone, valueRange = range, modifier = Modifier.weight(1f))
        Text(display, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(44.dp), maxLines = 1)
    }
}

@Composable
fun TextEditDialog(initial: String, title: String, fontId: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val s = LocalStr.current
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                placeholder = { Text(s.typeHere) },
                minLines = 3,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontRegistry.family(fontId)),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { onDone(text.trimEnd()) }, enabled = text.isNotBlank()) { Text(s.done) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(s.cancel) } },
    )
}

@Composable
fun CommentDialog(initial: String, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onDone: (text: String) -> Unit) {
    val s = LocalStr.current
    var text by remember { mutableStateOf(initial) }
    var name by remember { mutableStateOf(Prefs.author) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.comment) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, placeholder = { Text(s.commentHint) }, minLines = 3,
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(s.yourName) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(onClick = { Prefs.author = name.trim(); onDone(text.trim()) }, enabled = text.isNotBlank()) { Text(s.done) }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text(s.delete, color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text(s.cancel) }
            }
        },
    )
}

/** اختيار الخط + إضافة خط من الموبايل. */
@Composable
fun FontPickerDialog(selected: String, sample: String, onDismiss: () -> Unit, onPro: () -> Unit = {}, onPick: (String) -> Unit) {
    val s = LocalStr.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val ar = s.ar
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val f = withContext(Dispatchers.IO) { runCatching { FontRegistry.import(ctx, uri) }.getOrNull() }
            if (f == null) ctx.toast(s.badFont) else { ctx.toast(s.fontAdded); onPick(f.id) }
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Column(Modifier.padding(vertical = 16.dp)) {
                Text(s.font, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(FontRegistry.all(), key = { it.id }) { f ->
                        val ok = FontRegistry.usable(f.id)
                        FontRow(f, ar, sample.ifBlank { s.fontSample }, f.id == selected, locked = !ok) { if (ok) onPick(f.id) else onPro() }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { if (!com.naru.scanner.pro.Pro.active) onPro() else importer.launch(arrayOf("font/ttf", "font/otf", "font/*", "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt", "application/octet-stream")) }) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.addFont)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text(s.done) }
                }
            }
        }
    }
}

@Composable
fun FontRow(f: FontSpec, ar: Boolean, sample: String, selected: Boolean, locked: Boolean = false, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).background(bg).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                sample, fontFamily = FontRegistry.family(f.id), fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(f.label(ar), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (locked) com.naru.scanner.ui.common.ProBadge()
        else if (selected) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
    }
}

sealed interface SignResult {
    class Drawn(val strokes: List<FloatArray>, val aspect: Float, val color: Int, val strokeRel: Float) : SignResult
    class Typed(val text: String, val font: String, val color: Int) : SignResult
}

private val SignInks = listOf(0xFF111111, 0xFF1A3C9E, 0xFFC62828, 0xFF2E7D32).map { it.toInt() }

/** التوقيع: رسم بالإيد، أو كتابة بخط توقيع، أو توقيع محفوظ قبل كده. */
@Composable
fun SignatureSheet(onDismiss: () -> Unit, onDone: (SignResult) -> Unit) {
    val s = LocalStr.current
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Signatures.load(ctx) }
    var tab by remember { mutableIntStateOf(0) }
    var ink by remember { mutableIntStateOf(SignInks[0]) }
    var thickness by remember { mutableFloatStateOf(3.2f) }
    var keep by remember { mutableStateOf(true) }
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    val current = remember { mutableStateListOf<Offset>() }
    var name by remember { mutableStateOf(Prefs.author) }
    var typedFont by remember { mutableStateOf(Prefs.getString("signFont", "ruqaa")) }
    val density = LocalDensity.current
    val strokePx = with(density) { thickness.dp.toPx() }

    fun finishDrawn() {
        val pts = strokes.flatten()
        if (pts.isEmpty()) return
        val pad = strokePx
        val minX = pts.minOf { it.x } - pad
        val minY = pts.minOf { it.y } - pad
        val w = max(1f, pts.maxOf { it.x } + pad - minX)
        val h = max(1f, pts.maxOf { it.y } + pad - minY)
        val norm = strokes.map { st -> FloatArray(st.size * 2) { i -> if (i % 2 == 0) (st[i / 2].x - minX) / w else (st[i / 2].y - minY) / h } }
        val r = SignResult.Drawn(norm, w / h, ink, strokePx / w)
        if (keep) Signatures.add(ctx, SavedSignature(System.currentTimeMillis(), r.strokes, r.aspect, r.color, r.strokeRel))
        onDone(r)
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(s.signature, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                if (Signatures.list.isNotEmpty()) {
                    Text(s.mySignatures, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Signatures.list.forEach { sig ->
                            Box {
                                SignaturePreview(
                                    sig,
                                    Modifier.size(120.dp, 60.dp).clip(RoundedCornerShape(12.dp)).background(Color.White)
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                                        .clickable { onDone(SignResult.Drawn(sig.strokes, sig.aspect, sig.color, sig.strokeRel)) },
                                )
                                Box(
                                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp).clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.5f)).clickable { Signatures.remove(ctx, sig.id) },
                                    contentAlignment = Alignment.Center,
                                ) { Icon(Icons.Outlined.Close, s.delete, Modifier.size(14.dp), tint = Color.White) }
                            }
                        }
                    }
                }
                TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text(s.signDraw) })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text(s.signType) })
                }
                if (tab == 0) {
                    Box {
                        Canvas(
                            Modifier.fillMaxWidth().aspectRatio(2.2f).clip(RoundedCornerShape(16.dp)).background(Color.White)
                                .testTag("signPad")
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = { current.clear(); current.add(it) },
                                        onDrag = { ch, _ -> current.add(ch.position) },
                                        onDragEnd = { if (current.isNotEmpty()) strokes.add(current.toList()); current.clear() },
                                        onDragCancel = { current.clear() },
                                    )
                                }
                                .pointerInput(Unit) { detectTapGestures { strokes.add(listOf(it)) } },
                        ) {
                            // خط إرشادي
                            drawLine(Color(0xFFDADCE0), Offset(size.width * 0.08f, size.height * 0.74f), Offset(size.width * 0.92f, size.height * 0.74f), strokeWidth = 1.dp.toPx())
                            val st = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            fun draw(pts: List<Offset>) {
                                if (pts.size == 1) drawCircle(Color(ink), strokePx / 2f, pts[0])
                                else if (pts.size > 1) {
                                    val p = Path()
                                    p.moveTo(pts[0].x, pts[0].y)
                                    for (k in 1 until pts.size - 1) {
                                        val m = (pts[k] + pts[k + 1]) / 2f
                                        p.quadraticBezierTo(pts[k].x, pts[k].y, m.x, m.y)
                                    }
                                    p.lineTo(pts.last().x, pts.last().y)
                                    drawPath(p, Color(ink), style = st)
                                }
                            }
                            strokes.forEach { draw(it) }
                            draw(current.toList())
                        }
                        if (strokes.isNotEmpty()) {
                            TextButton(onClick = { strokes.clear() }, modifier = Modifier.align(Alignment.TopEnd)) { Text(s.clear) }
                        }
                    }
                    ColorDots(SignInks, ink) { ink = it }
                    LabeledSlider(s.thickness, thickness, 1.5f..8f, String.format(java.util.Locale.US, "%.1f", thickness), { thickness = it })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = keep, onCheckedChange = { keep = it })
                        Text(s.saveSignature, style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(s.typeName) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text(s.pickStyle, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val fonts = remember(FontRegistry.userFonts.size) { FontRegistry.all().sortedByDescending { it.script } }
                    LazyColumn(Modifier.heightIn(max = 220.dp).clip(RoundedCornerShape(14.dp)).background(Color.White)) {
                        items(fonts, key = { it.id }) { f ->
                            val sel = f.id == typedFont
                            Row(
                                Modifier.fillMaxWidth().clickable { typedFont = f.id }
                                    .background(if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent)
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    name.ifBlank { s.typeName }, fontFamily = FontRegistry.family(f.id), fontSize = 26.sp, color = Color(ink),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                                if (sel) Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    ColorDots(SignInks, ink) { ink = it }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text(s.cancel) }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = if (tab == 0) strokes.isNotEmpty() else name.isNotBlank(),
                        onClick = {
                            if (tab == 0) finishDrawn() else {
                                Prefs.author = name.trim()
                                Prefs.putString("signFont", typedFont)
                                onDone(SignResult.Typed(name.trim(), typedFont, ink))
                            }
                        },
                    ) { Text(s.done) }
                }
            }
        }
    }
}

@Composable
fun SignaturePreview(sig: SavedSignature, modifier: Modifier) {
    Canvas(modifier.padding(6.dp)) {
        val boxAspect = size.width / size.height
        val w: Float
        val h: Float
        if (sig.aspect > boxAspect) { w = size.width; h = size.width / sig.aspect } else { h = size.height; w = size.height * sig.aspect }
        val ox = (size.width - w) / 2f
        val oy = (size.height - h) / 2f
        val st = Stroke(width = (sig.strokeRel * w).coerceAtLeast(1f), cap = StrokeCap.Round, join = StrokeJoin.Round)
        for (pts in sig.strokes) {
            val n = pts.size / 2
            if (n == 0) continue
            val p = Path()
            p.moveTo(ox + pts[0] * w, oy + pts[1] * h)
            for (i in 1 until n) p.lineTo(ox + pts[i * 2] * w, oy + pts[i * 2 + 1] * h)
            if (n == 1) p.lineTo(ox + pts[0] * w + 0.5f, oy + pts[1] * h)
            drawPath(p, Color(sig.color), style = st)
        }
    }
}
