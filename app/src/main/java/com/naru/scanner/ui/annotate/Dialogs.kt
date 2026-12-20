package com.naru.scanner.ui.annotate

import android.graphics.Bitmap
import com.naru.scanner.i18n.LocalStr
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.naru.scanner.ui.common.LabeledRow
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

val InkColors = listOf(
    Color(0xFF111111),
    Color(0xFF1E3A8A),
    Color(0xFFC62828),
    Color(0xFF2E7D32),
    Color(0xFFE85D04),
)

@Composable
fun ColorRow(colors: List<Color>, selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        colors.forEachIndexed { i, c ->
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(c)
                    .border(if (i == selected) 3.dp else 1.dp, if (i == selected) MaterialTheme.colorScheme.primary else Color.Gray, CircleShape)
                    .clickable { onSelect(i) },
            )
        }
    }
}

@Composable
fun TextOverlayDialog(onDismiss: () -> Unit, onAdd: (text: String, color: Int, bold: Boolean) -> Unit) {
    val s = LocalStr.current
    var text by remember { mutableStateOf("") }
    var colorIdx by remember { mutableIntStateOf(0) }
    var bold by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.addText) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(s.typeHere) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
                ColorRow(InkColors, colorIdx) { colorIdx = it }
                LabeledRow(s.bold) { Switch(checked = bold, onCheckedChange = { bold = it }) }
                Text(
                    s.dragHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(text.trim(), InkColors[colorIdx].toArgb(), bold) }, enabled = text.isNotBlank()) {
                Text(s.add)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(s.cancel) } },
    )
}

@Composable
fun SignatureDialog(onDismiss: () -> Unit, onDone: (Bitmap) -> Unit) {
    val s = LocalStr.current
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    val current = remember { mutableStateListOf<Offset>() }
    var colorIdx by remember { mutableIntStateOf(0) }
    var thickness by remember { mutableFloatStateOf(3.5f) }
    val density = LocalDensity.current
    val strokePx = with(density) { thickness.dp.toPx() }
    val ink = InkColors[colorIdx]

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(s.drawSignature, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = { current.clear(); current.add(it) },
                                onDrag = { change, _ -> current.add(change.position) },
                                onDragEnd = {
                                    if (current.isNotEmpty()) strokes.add(current.toList())
                                    current.clear()
                                },
                                onDragCancel = { current.clear() },
                            )
                        }
                        .pointerInput(Unit) {
                            detectTapGestures { strokes.add(listOf(it)) }
                        },
                ) {
                    val style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    fun draw(points: List<Offset>) {
                        if (points.size == 1) {
                            drawCircle(ink, radius = strokePx / 2f, center = points[0])
                        } else if (points.size > 1) {
                            val p = Path()
                            p.moveTo(points[0].x, points[0].y)
                            for (k in 1 until points.size) p.lineTo(points[k].x, points[k].y)
                            drawPath(p, ink, style = style)
                        }
                    }
                    strokes.forEach { draw(it) }
                    draw(current.toList())
                }
                ColorRow(InkColors.take(3), colorIdx) { colorIdx = it }
                LabeledRow(s.thickness) {
                    Slider(value = thickness, onValueChange = { thickness = it }, valueRange = 1.5f..8f, modifier = Modifier.fillMaxWidth(0.6f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { strokes.clear(); current.clear() }) { Text(s.clear) }
                    Box(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text(s.cancel) }
                    Button(
                        onClick = { signatureBitmap(strokes.toList(), strokePx, ink.toArgb())?.let(onDone) },
                        enabled = strokes.isNotEmpty(),
                    ) { Text(s.done) }
                }
            }
        }
    }
}

/** يحوّل الرسمة لصورة شفافة مقصوصة على قد التوقيع، بدقة الضعف. */
private fun signatureBitmap(strokes: List<List<Offset>>, strokePx: Float, color: Int): Bitmap? {
    val pts = strokes.flatten()
    if (pts.isEmpty()) return null
    val pad = strokePx * 2f
    val minX = pts.minOf { it.x } - pad
    val minY = pts.minOf { it.y } - pad
    val maxX = pts.maxOf { it.x } + pad
    val maxY = pts.maxOf { it.y } + pad
    val k = 2f
    val w = ceil((maxX - minX) * k).toInt().coerceIn(8, 4000)
    val h = ceil((maxY - minY) * k).toInt().coerceIn(8, 4000)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    c.scale(k, k)
    c.translate(-minX, -minY)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = strokePx
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
    for (s in strokes) {
        if (s.size == 1) {
            c.drawCircle(s[0].x, s[0].y, strokePx / 2f, dot)
        } else if (s.size > 1) {
            val p = android.graphics.Path()
            p.moveTo(s[0].x, s[0].y)
            for (i in 1 until s.size) p.lineTo(s[i].x, s[i].y)
            c.drawPath(p, paint)
        }
    }
    // نتأكد إن المقاس منطقي
    if (max(w, h) < 8 || min(w, h) < 1) return null
    return bmp
}
