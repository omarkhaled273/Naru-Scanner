package com.naru.scanner.ui.viewer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.BrandingWatermark
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.pdf.PdfSession
import com.naru.scanner.ui.Tool
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.home.MenuItem
import com.naru.scanner.ui.openTool
import com.naru.scanner.util.copyFileToUri
import com.naru.scanner.util.shareFiles
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private sealed interface OpenState {
    data object Loading : OpenState
    class Ready(val session: PdfSession, val sizes: List<IntArray>) : OpenState
    data object Locked : OpenState
    data object Broken : OpenState
}

@Composable
fun ViewerScreen(nav: NavHostController, file: File) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }

    val state by produceState<OpenState>(OpenState.Loading, file.absolutePath) {
        value = try {
            val s = PdfSession.open(file)
            OpenState.Ready(s, s.allSizes())
        } catch (se: SecurityException) {
            OpenState.Locked
        } catch (t: Throwable) {
            OpenState.Broken
        }
    }
    DisposableEffect(state) {
        val s = state
        onDispose { if (s is OpenState.Ready) s.session.close() }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.copyFileToUri(file, uri) }.isSuccess }
            ctx.toast(if (ok) "اتحفظ على الجهاز" else "مقدرتش أحفظ الملف")
        }
    }

    val pageCount = (state as? OpenState.Ready)?.session?.pageCount

    Scaffold(
        topBar = {
            NaruTopBar(
                title = stripPdf(file.name),
                subtitle = pageCount?.let { "$it صفحة" },
                onBack = { nav.popBackStack() },
            ) {
                IconButton(onClick = { ctx.shareFiles(listOf(file)) }) { Icon(Icons.Outlined.Share, "مشاركة") }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "المزيد") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        fun go(t: Tool) { menu = false; nav.openTool(t, file) }
                        MenuItem("حفظ على الجهاز", Icons.Outlined.SaveAlt) { menu = false; exportLauncher.launch(file.name) }
                        HorizontalDivider()
                        MenuItem("كتابة وتوقيع", Icons.Outlined.Gesture) { go(Tool.EDIT) }
                        MenuItem("ترتيب الصفحات", Icons.Outlined.ViewModule) { go(Tool.ORGANIZE) }
                        MenuItem("استخراج الصور", Icons.Outlined.Collections) { go(Tool.EXTRACT_IMAGES) }
                        MenuItem("تحويل لصور", Icons.Outlined.Image) { go(Tool.PDF_TO_IMAGES) }
                        MenuItem("تقسيم واستخراج", Icons.Outlined.ContentCut) { go(Tool.SPLIT) }
                        MenuItem("علامة مائية", Icons.AutoMirrored.Outlined.BrandingWatermark) { go(Tool.WATERMARK) }
                        MenuItem("ترقيم الصفحات", Icons.Outlined.FormatListNumbered) { go(Tool.PAGE_NUMBERS) }
                        MenuItem("ضغط", Icons.Outlined.UnfoldLess) { go(Tool.COMPRESS) }
                        MenuItem("حماية بكلمة سر", Icons.Outlined.Lock) { go(Tool.PROTECT) }
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(Color(0xFF1E1E22))) {
            when (val s = state) {
                OpenState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                OpenState.Locked -> Box(Modifier.align(Alignment.Center)) {
                    EmptyState("الملف محمي بكلمة سر", "عشان تعرضه أو تعدّله، شيل كلمة السر الأول (محتاج تكون عارفها).") {
                        Button(onClick = { nav.openTool(Tool.UNLOCK, file) }) {
                            Icon(Icons.Outlined.LockOpen, null)
                            Text("  إزالة كلمة السر")
                        }
                    }
                }
                OpenState.Broken -> Box(Modifier.align(Alignment.Center)) {
                    EmptyState("مقدرتش أفتح الملف", "ممكن يكون الملف بايظ أو مش PDF.")
                }
                is OpenState.Ready -> PdfPages(s.session, s.sizes)
            }
        }
    }
}

/** عرض الصفحات مع زوم بصباعين. */
@Composable
private fun PdfPages(session: PdfSession, sizes: List<IntArray>) {
    val listState = rememberLazyListState()
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    val current by remember { derivedStateOf { listState.firstVisibleItemIndex + 1 } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val renderWidth = ((widthPx - with(density) { 24.dp.toPx() }) * (if (scale > 1.6f) 2f else 1f)).roundToInt().coerceIn(200, 2600)

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                scale = (scale * zoom).coerceIn(1f, 5f)
                                val maxOff = (size.width * (scale - 1f)) / 2f
                                offsetX = (offsetX + pan.x).coerceIn(-maxOff, maxOff)
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (scale <= 1.01f) { scale = 1f; offsetX = 0f }
                    }
                }
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offsetX
                },
        ) {
            items(sizes.size) { i ->
                val sz = sizes[i]
                val ratio = sz[0].toFloat() / sz[1].coerceAtLeast(1)
                val bmp by produceState<android.graphics.Bitmap?>(null, i, renderWidth) {
                    value = session.render(i, renderWidth)
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(ratio.coerceIn(0.1f, 10f))
                        .shadow(4.dp, RoundedCornerShape(4.dp))
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    val b = bmp
                    if (b != null) {
                        Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    } else {
                        CircularProgressIndicator(color = Color(0xFFCCCCCC))
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
            shape = RoundedCornerShape(50),
            color = Color.Black.copy(alpha = 0.65f),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                Text("$current / ${sizes.size}", color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
