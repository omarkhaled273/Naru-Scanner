package com.naru.scanner.scan

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.ui.common.NaruTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.roundToInt

/** تعديل حواف الورقة بالصباع: 4 زوايا + نص كل ضلع، ومكبّر وقت السحب. */
@Composable
fun CropScreen(nav: NavHostController, pageId: Long) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    val page = ScanSession.byId(pageId)
    if (page == null) {
        nav.popBackStack()
        return
    }
    val bmp by produceState<Bitmap?>(null, page.id) {
        value = withContext(Dispatchers.Default) { ScanProcessor.decode(ctx, page.file, 1800) }
    }
    // نسخة محلية من النقط (بتتحفظ لما ندوس تم)
    val pts = remember { page.quad.points.map { PointF(it.x, it.y) }.toMutableList() }
    var tick by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(-1) }
    var finger by remember { mutableStateOf<Offset?>(null) }

    fun setQuad(q: Quad) {
        q.points.forEachIndexed { i, p -> pts[i] = PointF(p.x, p.y) }
        tick++
    }

    Scaffold(
        topBar = { NaruTopBar(title = s.cropTitle, onBack = { nav.popBackStack() }) },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                val b = bmp ?: return@OutlinedButton
                                scope.launch {
                                    val q = withContext(Dispatchers.Default) { if (page.aspect > 0f) DocDetector.detectCard(b, page.aspect) else DocDetector.detect(b, 1024) }
                                    setQuad(q ?: Quad.inset(0.03f))
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Outlined.AutoFixHigh, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(s.autoDetect, maxLines = 1)
                        }
                        OutlinedButton(onClick = { setQuad(Quad.FULL) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Outlined.CropFree, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(s.fullImage, maxLines = 1)
                        }
                    }
                    Button(
                        onClick = {
                            page.quad = Quad(pts[0], pts[1], pts[2], pts[3]).copyPoints()
                            page.version++
                            nav.popBackStack()
                        },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(s.done)
                    }
                }
            }
        },
    ) { pad ->
        Box(
            Modifier.padding(pad).fillMaxSize().background(Color(0xFF101013)).padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            val b = bmp
            if (b == null) {
                CircularProgressIndicator()
            } else {
                val img = remember(b) { b.asImageBitmap() }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    CropCanvas(img, pts, tick, dragging, finger,
                        onDrag = { i, f -> dragging = i; finger = f; tick++ },
                        onEnd = { dragging = -1; finger = null; tick++ })
                }
            }
        }
    }
}

@Composable
private fun CropCanvas(
    img: ImageBitmap,
    pts: MutableList<PointF>,
    tick: Int,
    dragging: Int,
    finger: Offset?,
    onDrag: (Int, Offset) -> Unit,
    onEnd: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val ratio = img.width.toFloat() / img.height
        val boxRatio = maxWidth / maxHeight
        val dw = if (boxRatio > ratio) maxHeight * ratio else maxWidth
        val dh = if (boxRatio > ratio) maxHeight else maxWidth / ratio
        val wPx = with(density) { dw.toPx() }
        val hPx = with(density) { dh.toPx() }
        val touch = with(density) { 44.dp.toPx() }

        Canvas(
            Modifier
                .size(dw, dh)
                .pointerInput(wPx, hPx) {
                    var active = -1
                    detectDragGestures(
                        onDragStart = { pos ->
                            // أقرب مقبض (زاوية أو نص ضلع)
                            val handles = handlePositions(pts, wPx, hPx)
                            val nearest = handles.indices.minByOrNull { hypot(handles[it].x - pos.x, handles[it].y - pos.y) } ?: -1
                            active = if (nearest >= 0 && hypot(handles[nearest].x - pos.x, handles[nearest].y - pos.y) < touch * 1.6f) nearest else -1
                            if (active >= 0) onDrag(active, pos)
                        },
                        onDrag = { change, amount ->
                            if (active < 0) return@detectDragGestures
                            change.consume()
                            val dx = amount.x / wPx
                            val dy = amount.y / hPx
                            if (active < 4) {
                                val p = pts[active]
                                pts[active] = PointF((p.x + dx).coerceIn(0f, 1f), (p.y + dy).coerceIn(0f, 1f))
                            } else {
                                // نص ضلع: بيحرّك الزاويتين
                                val a = active - 4
                                val b = (a + 1) % 4
                                for (k in listOf(a, b)) {
                                    val p = pts[k]
                                    pts[k] = PointF((p.x + dx).coerceIn(0f, 1f), (p.y + dy).coerceIn(0f, 1f))
                                }
                            }
                            onDrag(active, change.position)
                        },
                        onDragEnd = { active = -1; onEnd() },
                        onDragCancel = { active = -1; onEnd() },
                    )
                },
        ) {
            if (tick < 0) return@Canvas // قراءة tick عشان الرسم يتحدث مع السحب
            drawImage(img, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
            val p = pts.map { Offset(it.x * size.width, it.y * size.height) }
            val quad = Path().apply {
                moveTo(p[0].x, p[0].y); lineTo(p[1].x, p[1].y); lineTo(p[2].x, p[2].y); lineTo(p[3].x, p[3].y); close()
            }
            // تعتيم برّه الورقة
            val outside = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(0f, 0f, size.width, size.height))
                addPath(quad)
            }
            drawPath(outside, Color.Black.copy(alpha = 0.55f))
            drawPath(quad, accent, style = Stroke(width = 2.5.dp.toPx(), join = StrokeJoin.Round))
            val handles = handlePositions(pts, size.width, size.height)
            handles.forEachIndexed { i, h ->
                val r = if (i < 4) 11.dp.toPx() else 7.dp.toPx()
                drawCircle(Color.White, radius = r + 2.dp.toPx(), center = h)
                drawCircle(if (i == dragging) Color.White else accent, radius = r, center = h)
            }
            // المكبّر
            if (dragging >= 0 && finger != null) {
                val lens = 110.dp.toPx()
                val zoom = 2.6f
                val leftSide = finger.x > size.width / 2
                val center = Offset(if (leftSide) lens / 2 + 8.dp.toPx() else size.width - lens / 2 - 8.dp.toPx(), lens / 2 + 8.dp.toPx())
                val target = handles[dragging]
                val circle = Path().apply { addOval(Rect(center, lens / 2)) }
                clipPath(circle, ClipOp.Intersect) {
                    drawRect(Color.Black, topLeft = Offset(center.x - lens / 2, center.y - lens / 2), size = Size(lens, lens))
                    val scaleX = img.width / size.width
                    val scaleY = img.height / size.height
                    val srcW = lens / zoom * scaleX
                    val srcH = lens / zoom * scaleY
                    val sx = (target.x * scaleX - srcW / 2).roundToInt()
                    val sy = (target.y * scaleY - srcH / 2).roundToInt()
                    drawImage(
                        img,
                        srcOffset = IntOffset(sx, sy),
                        srcSize = IntSize(srcW.roundToInt().coerceAtLeast(1), srcH.roundToInt().coerceAtLeast(1)),
                        dstOffset = IntOffset((center.x - lens / 2).roundToInt(), (center.y - lens / 2).roundToInt()),
                        dstSize = IntSize(lens.roundToInt(), lens.roundToInt()),
                    )
                    drawLine(accent, Offset(center.x - 14.dp.toPx(), center.y), Offset(center.x + 14.dp.toPx(), center.y), strokeWidth = 2.dp.toPx())
                    drawLine(accent, Offset(center.x, center.y - 14.dp.toPx()), Offset(center.x, center.y + 14.dp.toPx()), strokeWidth = 2.dp.toPx())
                }
                drawCircle(Color.White, radius = lens / 2, center = center, style = Stroke(width = 3.dp.toPx()))
            }
        }
    }
}

/** 4 زوايا ثم نص كل ضلع. */
private fun handlePositions(pts: List<PointF>, w: Float, h: Float): List<Offset> {
    val c = pts.map { Offset(it.x * w, it.y * h) }
    val mids = (0 until 4).map { i -> val a = c[i]; val b = c[(i + 1) % 4]; Offset((a.x + b.x) / 2, (a.y + b.y) / 2) }
    return c + mids
}
