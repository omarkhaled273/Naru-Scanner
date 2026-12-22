package com.naru.scanner.ui.viewer

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.pdf.NoteInfo
import com.naru.scanner.pdf.PdfSession
import com.naru.scanner.pdf.TextHit
import com.naru.scanner.ui.editor.Painter
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** نقل لصفحة (ومكان جواها بالـ points لو نتيجة بحث). */
class Jump(val page: Int, val y: Float? = null, val smooth: Boolean = true)

/** ألوان القراءة الليلية: الورق غامق والكلام فاتح من غير أبيض يوجع العين. */
val nightFilter: ColorFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            -0.86f, 0f, 0f, 0f, 243f,
            0f, -0.86f, 0f, 0f, 243f,
            0f, 0f, -0.86f, 0f, 243f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)
val nightPaper = Color(0xFF18181A)

@Composable
fun NotePin(color: Int, modifier: Modifier) {
    Canvas(modifier) {
        drawIntoCanvas { Painter.drawNoteIcon(it.nativeCanvas, size.width / 2f, size.height / 2f, size.minDimension, color, false) }
    }
}

/**
 * عرض الصفحات: زوم بصباعين حوالين الصوابع، سحب في كل الاتجاهات وانت مكبّر
 * (من أول صفحة لآخر صفحة)، ودبل تاب للتكبير/الرجوع.
 */
@Composable
fun PdfPages(
    session: PdfSession,
    sizes: List<IntArray>,
    notes: List<NoteInfo>,
    night: Boolean,
    hits: List<TextHit>,
    activeHit: Int,
    bookmarks: Set<Int>,
    startPage: Int,
    jump: Jump?,
    onJumped: () -> Unit,
    onPage: (Int) -> Unit,
    onPages: () -> Unit,
    onNote: (NoteInfo) -> Unit,
) {
    val s = LocalStr.current
    val listState = rememberLazyListState(startPage.coerceIn(0, (sizes.size - 1).coerceAtLeast(0)))
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var ox by remember { mutableFloatStateOf(0f) }
    var oy by remember { mutableFloatStateOf(0f) }
    var settled by remember { mutableFloatStateOf(1f) }
    val anim = remember { Animatable(0f) }
    var fling by remember { mutableStateOf<Job?>(null) }
    // الصفحة الحالية = أكتر صفحة ظاهرة على الشاشة
    val current by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val h = info.viewportSize.height.toFloat()
            val top = -oy / scale + info.viewportStartOffset
            val bottom = top + h / scale
            info.visibleItemsInfo.maxByOrNull { min(bottom, (it.offset + it.size).toFloat()) - max(top, it.offset.toFloat()) }?.index ?: listState.firstVisibleItemIndex
        }
    }
    LaunchedEffect(current) { onPage(current) }

    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val density = LocalDensity.current
        val W = constraints.maxWidth.toFloat()
        val H = constraints.maxHeight.toFloat()
        val baseW = W - with(density) { 24.dp.toPx() }
        val level = when {
            settled < 1.6f -> 1f
            settled < 2.8f -> 2f
            else -> 3f
        }
        val renderWidth = (baseW * level).roundToInt().coerceIn(200, 2400)

        LaunchedEffect(jump) {
            val j = jump ?: return@LaunchedEffect
            scale = 1f; ox = 0f; oy = 0f; settled = 1f
            val sz = sizes.getOrNull(j.page)
            // نتيجة البحث بتيجي في الثلث الأول من الشاشة
            val off = if (j.y == null || sz == null) 0 else (j.y * baseW / sz[0].coerceAtLeast(1) - H * 0.3f).roundToInt()
            runCatching { if (j.smooth) listState.animateScrollToItem(j.page, off) else listState.scrollToItem(j.page, off) }
            onJumped()
        }

        fun clampX(v: Float) = v.coerceIn(-(scale - 1f) * W, 0f)
        fun clampY(v: Float) = v.coerceIn(-(scale - 1f) * H, 0f)

        /** سحب رأسي: الأول جوه الصفحة المكبرة، والباقي يحرّك القائمة. */
        fun panY(dy: Float): Boolean {
            val ny = oy + dy
            val c = clampY(ny)
            val left = ny - c
            oy = c
            if (left != 0f) {
                val used = listState.dispatchRawDelta(-left / scale)
                return used != 0f
            }
            return true
        }

        fun zoomAround(k: Float, c: Offset) {
            val s1 = (scale * k).coerceIn(1f, 5f)
            val kk = s1 / scale
            ox = c.x - (c.x - ox) * kk
            oy = c.y - (c.y - oy) * kk
            scale = s1
            ox = clampX(ox)
            oy = clampY(oy)
        }

        Box(
            Modifier
                .fillMaxSize()
                .testTag("viewerPages")
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        fling?.cancel()
                        val vt = VelocityTracker()
                        vt.addPosition(down.uptimeMillis, down.position)
                        var multi = false
                        var last = down.position
                        var lastC = Offset.Zero
                        var lastSpan = 0f
                        do {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.size >= 2) {
                                val c = pressed.fold(Offset.Zero) { a, ch -> a + ch.position } / pressed.size.toFloat()
                                val span = pressed.sumOf { (it.position - c).getDistance().toDouble() }.toFloat() / pressed.size
                                if (multi && lastSpan > 1f && span > 1f) {
                                    zoomAround(span / lastSpan, c)
                                    ox = clampX(ox + (c.x - lastC.x))
                                    panY(c.y - lastC.y)
                                }
                                multi = true
                                lastC = c
                                lastSpan = span
                                ev.changes.forEach { it.consume() }
                            } else if (pressed.size == 1) {
                                val ch = pressed[0]
                                if (scale > 1.01f && !multi) {
                                    val d = ch.position - last
                                    ox = clampX(ox + d.x)
                                    panY(d.y)
                                    vt.addPosition(ch.uptimeMillis, ch.position)
                                    ch.consume()
                                }
                                last = ch.position
                            }
                        } while (ev.changes.any { it.pressed })
                        if (scale < 1.03f) { scale = 1f; ox = 0f; oy = 0f }
                        settled = scale
                        if (scale > 1.01f && !multi) {
                            val v = vt.calculateVelocity()
                            fling = scope.launch {
                                var prevX = 0f
                                var prevY = 0f
                                val sx = AnimationState(0f, v.x)
                                launch {
                                    sx.animateDecay(exponentialDecay(1.6f)) {
                                        ox = clampX(ox + (value - prevX)); prevX = value
                                    }
                                }
                                AnimationState(0f, v.y).animateDecay(exponentialDecay(1.6f)) {
                                    if (!panY(value - prevY)) cancelAnimation()
                                    prevY = value
                                }
                            }
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { p ->
                        val target = if (scale > 1.05f) 1f else 2.5f
                        val from = scale
                        val ox0 = ox
                        val oy0 = oy
                        scope.launch {
                            anim.snapTo(0f)
                            anim.animateTo(1f, tween(260)) {
                                if (target == 1f) {
                                    scale = from + (1f - from) * value
                                    ox = ox0 * (1f - value)
                                    oy = oy0 * (1f - value)
                                } else {
                                    zoomAround((from + (target - from) * value) / scale, p)
                                }
                            }
                            settled = scale
                        }
                    })
                },
        ) {
            LazyColumn(
                state = listState,
                userScrollEnabled = scale <= 1.01f,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 76.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = scale
                        scaleY = scale
                        translationX = ox
                        translationY = oy
                    },
            ) {
                items(sizes.size) { i ->
                    val sz = sizes[i]
                    val ratio = sz[0].toFloat() / sz[1].coerceAtLeast(1)
                    var bmp by remember(i) { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(i, renderWidth) {
                        session.render(i, renderWidth)?.let { bmp = it }
                    }
                    BoxWithConstraints(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(ratio.coerceIn(0.1f, 10f))
                            .shadow(4.dp, RoundedCornerShape(4.dp))
                            .background(if (night) nightPaper else Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        val b = bmp
                        if (b != null) {
                            Image(
                                b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds,
                                filterQuality = FilterQuality.High, colorFilter = if (night) nightFilter else null,
                            )
                        } else {
                            CircularProgressIndicator(color = Color(0xFFCCCCCC))
                        }
                        // نتايج البحث
                        val mine = hits.withIndex().filter { it.value.page == i }
                        if (mine.isNotEmpty()) Canvas(Modifier.fillMaxSize()) {
                            val k = size.width / sz[0].coerceAtLeast(1)
                            for ((n, h) in mine) for (r in h.rects) {
                                val on = n == activeHit
                                val pad = 1.5f * k
                                val tl = Offset(r[0] * k - pad, r[1] * k)
                                val box = Size(r[2] * k + 2 * pad, r[3] * k)
                                drawRoundRect(
                                    if (on) Color(0xFFFF8A1F) else Color(0xFFFFE14D), tl, box, CornerRadius(2f * k),
                                    alpha = if (night) (if (on) 0.55f else 0.35f) else (if (on) 0.85f else 0.7f),
                                    blendMode = if (night) BlendMode.SrcOver else BlendMode.Multiply,
                                )
                            }
                        }
                        if (i in bookmarks) Icon(
                            Icons.Outlined.Bookmark, null, tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.TopEnd).padding(end = 10.dp).size(26.dp),
                        )
                        // التعليقات
                        val bw = constraints.maxWidth.toFloat()
                        val bh = constraints.maxHeight.toFloat()
                        val pin = with(density) { 26.dp.toPx() }
                        notes.filter { it.page == i }.forEach { n ->
                            val px = n.x / sz[0].coerceAtLeast(1) * bw
                            val py = n.y / sz[1].coerceAtLeast(1) * bh
                            Box(
                                Modifier
                                    // من شمال الصفحة دايماً (حتى لو الواجهة عربي)
                                    .align(AbsoluteAlignment.TopLeft)
                                    .absoluteOffset { IntOffset((px - pin / 2).roundToInt(), (py - pin / 2).roundToInt()) }
                                    .size(26.dp)
                                    .graphicsLayer { scaleX = 1f / scale; scaleY = 1f / scale }
                                    .clickable { onNote(n) },
                            ) { NotePin(n.color, Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }

        // عدّاد الصفحات: أسهم للتنقل، ودوسة على الرقم تفتح كل الصفحات
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
            shape = RoundedCornerShape(50),
            color = Color(0xE6202024),
            shadowElevation = 6.dp,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
                fun go(d: Int) { scope.launch { scale = 1f; ox = 0f; oy = 0f; settled = 1f; runCatching { listState.animateScrollToItem((current + d).coerceIn(0, sizes.size - 1)) } } }
                IconButton(onClick = { go(-1) }, enabled = current > 0, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Outlined.KeyboardArrowUp, s.prevPage, tint = Color.White.copy(alpha = if (current > 0) 1f else 0.35f))
                }
                Row(
                    Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onPages).padding(horizontal = 10.dp, vertical = 8.dp).testTag("pagePill"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${current + 1} / ${sizes.size}", color = Color.White, style = MaterialTheme.typography.labelLarge.copy(textDirection = TextDirection.Ltr), fontWeight = FontWeight.Bold)
                    if (scale > 1.05f) Text("  ${(scale * 100).roundToInt()}%", color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium)
                }
                IconButton(onClick = { go(1) }, enabled = current < sizes.size - 1, modifier = Modifier.size(42.dp)) {
                    Icon(Icons.Outlined.KeyboardArrowDown, s.nextPage, tint = Color.White.copy(alpha = if (current < sizes.size - 1) 1f else 0.35f))
                }
            }
        }
    }
}
