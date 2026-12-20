package com.naru.scanner.ui.viewer

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.BrandingWatermark
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.pdf.NoteInfo
import com.naru.scanner.pdf.PdfEditor
import com.naru.scanner.pdf.PdfSession
import com.naru.scanner.ui.Tool
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material3.OutlinedButton
import com.naru.scanner.data.Library
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.pdf.PdfOps
import com.naru.scanner.pro.Pro
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.common.ProBadge
import com.naru.scanner.ui.common.TextInputDialog
import com.naru.scanner.ui.common.ConfirmDialog
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.editor.CommentDialog
import com.naru.scanner.ui.editor.Painter
import com.naru.scanner.ui.home.MenuItem
import com.naru.scanner.ui.openTool
import com.naru.scanner.util.copyFileToUri
import com.naru.scanner.util.formatDate
import com.naru.scanner.util.shareFiles
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    var openNote by remember { mutableStateOf<NoteInfo?>(null) }
    var editNote by remember { mutableStateOf<NoteInfo?>(null) }
    var delNote by remember { mutableStateOf<NoteInfo?>(null) }
    var showList by remember { mutableStateOf(false) }
    var jumpTo by remember { mutableStateOf<Int?>(null) }
    var askPassword by remember { mutableStateOf(false) }
    var wrongPw by remember { mutableStateOf(false) }
    var keeping by remember { mutableStateOf(false) }
    // نسخة متفكّة بكلمة السر = للعرض بس. المشاركة والحفظ بيبقوا للملف الأصلي المحمي (عمرها ما تطلع من غير باسورد)
    val viewOnly = remember(file) { Library.isViewOnly(ctx, file) }
    val source = remember(file) { if (viewOnly) Library.viewSource(file) else file }
    // ملف من برّه (نسخة مؤقتة): مش في ملفاتك
    val external = remember(file) { source != null && Library.isExternal(ctx, source) }

    fun keep() {
        keeping = true
        scope.launch {
            val src = source ?: return@launch
            val r = withContext(Dispatchers.IO) { runCatching { Library.keep(ctx, src) } }
            keeping = false
            r.onSuccess { f ->
                PublicFolder.syncAsync(ctx)
                ctx.toast(s.savedToFiles)
                nav.navigate(Routes.viewer(f)) {
                    popUpTo(Routes.VIEWER_PATTERN) { inclusive = true }
                }
            }.onFailure { ctx.toast(s.cantSave) }
        }
    }

    fun openWithPassword(pw: String) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { PdfOps.decryptToTemp(ctx, file, pw) } }
            r.onSuccess { f ->
                askPassword = false
                wrongPw = false
                Library.rememberViewSource(f, file)
                nav.navigate(Routes.viewer(f)) { popUpTo(Routes.VIEWER_PATTERN) { inclusive = true } }
            }.onFailure { wrongPw = true }
        }
    }

    val state by produceState<OpenState>(OpenState.Loading, file.absolutePath, version) {
        value = try {
            val ses = PdfSession.open(file)
            OpenState.Ready(ses, ses.allSizes())
        } catch (se: SecurityException) {
            OpenState.Locked
        } catch (t: Throwable) {
            OpenState.Broken
        }
    }
    DisposableEffect(state) {
        val st = state
        onDispose { if (st is OpenState.Ready) st.session.close() }
    }
    val notes by produceState(emptyList<NoteInfo>(), file.absolutePath, version, state is OpenState.Ready) {
        value = if (state is OpenState.Ready) withContext(Dispatchers.IO) { PdfEditor.readNotes(file) } else emptyList()
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) scope.launch {
            val src = source
            val ok = src != null && withContext(Dispatchers.IO) { runCatching { ctx.copyFileToUri(src, uri) }.isSuccess }
            ctx.toast(if (ok) s.savedToDevice else s.cantSave)
        }
    }

    fun changeNote(n: NoteInfo, text: String?) {
        scope.launch {
            // ملف من برّه: التعديل بيتحفظ كنسخة في ملفاتك
            val out = if (external) Library.newFile(ctx, stripPdf(file.name)) else file
            val r = withContext(Dispatchers.IO) { runCatching { PdfEditor.editNote(file, out, n.page, n.index, text) } }
            if (r.isSuccess) {
                ctx.toast(s.saved)
                if (out != file) {
                    PublicFolder.syncAsync(ctx)
                    nav.navigate(Routes.viewer(out)) { popUpTo(Routes.VIEWER_PATTERN) { inclusive = true } }
                } else version++
            } else ctx.toast(s.problemWith(r.exceptionOrNull()?.message ?: ""))
        }
    }

    val pageCount = (state as? OpenState.Ready)?.session?.pageCount

    Scaffold(
        topBar = {
            NaruTopBar(
                title = stripPdf(file.name),
                subtitle = pageCount?.let { s.pages(it) + if (viewOnly) "  •  " + s.viewOnly else "" },
                onBack = { nav.popBackStack() },
            ) {
                if (notes.isNotEmpty()) {
                    IconButton(onClick = { showList = true }) {
                        BadgedBox(badge = { Badge { Text("${notes.size}") } }) { Icon(Icons.Outlined.ChatBubbleOutline, s.comments) }
                    }
                }
                val src = source
                if (viewOnly) {
                    // للعرض بس: مشاركة/حفظ الأصلي المحمي، أو فك الحماية (Pro)
                    if (src != null) {
                        IconButton(onClick = { ctx.shareFiles(listOf(src)) }) { Icon(Icons.Outlined.Share, s.share) }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, s.more) }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                MenuItem(s.saveToDevice, Icons.Outlined.SaveAlt) { menu = false; exportLauncher.launch(src.name) }
                                MenuItem(s.tUnlock, Icons.Outlined.LockOpen) { menu = false; nav.openTool(Tool.UNLOCK, src) }
                            }
                        }
                    }
                    return@NaruTopBar
                }
                IconButton(onClick = { ctx.shareFiles(listOf(file)) }) { Icon(Icons.Outlined.Share, s.share) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, s.more) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        fun go(t: Tool) { menu = false; nav.openTool(t, file) }
                        MenuItem(s.saveToDevice, Icons.Outlined.SaveAlt) { menu = false; exportLauncher.launch(file.name) }
                        HorizontalDivider()
                        MenuItem(s.tEdit, Icons.Outlined.Edit) { go(Tool.EDIT) }
                        MenuItem(s.comments, Icons.Outlined.ChatBubbleOutline) { menu = false; showList = true }
                        MenuItem(s.tOrganize, Icons.Outlined.ViewModule) { go(Tool.ORGANIZE) }
                        MenuItem(s.tExtract, Icons.Outlined.Collections) { go(Tool.EXTRACT_IMAGES) }
                        MenuItem(s.toImages, Icons.Outlined.Image) { go(Tool.PDF_TO_IMAGES) }
                        MenuItem(s.tSplit, Icons.Outlined.ContentCut) { go(Tool.SPLIT) }
                        MenuItem(s.tWatermark, Icons.AutoMirrored.Outlined.BrandingWatermark) { go(Tool.WATERMARK) }
                        MenuItem(s.tNumbers, Icons.Outlined.FormatListNumbered) { go(Tool.PAGE_NUMBERS) }
                        MenuItem(s.compress, Icons.Outlined.UnfoldLess) { go(Tool.COMPRESS) }
                        MenuItem(s.tProtect, Icons.Outlined.Lock) { go(Tool.PROTECT) }
                    }
                }
            }
        },
        floatingActionButton = {
            if (state is OpenState.Ready) {
                Row(Modifier.navigationBarsPadding(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (external) {
                        ExtendedFloatingActionButton(
                            onClick = { if (!keeping) keep() },
                            icon = { Icon(Icons.Outlined.LibraryAdd, null) },
                            text = { Text(s.saveToFiles, fontWeight = FontWeight.Bold) },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.testTag("keepFile"),
                        )
                    }
                    if (!viewOnly) ExtendedFloatingActionButton(
                        onClick = { nav.openTool(Tool.EDIT, file) },
                        icon = { Icon(Icons.Outlined.Edit, null) },
                        text = { Text(s.edit, fontWeight = FontWeight.Bold) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(Color(0xFF1E1E22))) {
            when (val st = state) {
                OpenState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                OpenState.Locked -> Box(Modifier.align(Alignment.Center)) {
                    EmptyState(s.lockedTitle, s.lockedBody) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { wrongPw = false; askPassword = true }, modifier = Modifier.testTag("openWithPassword")) {
                                Icon(Icons.Outlined.Key, null)
                                Text("  " + s.openWithPassword)
                            }
                            OutlinedButton(onClick = { nav.openTool(Tool.UNLOCK, file) }) {
                                Icon(Icons.Outlined.LockOpen, null)
                                Text("  " + s.tUnlock + "  ")
                                if (!Pro.active) ProBadge()
                            }
                        }
                    }
                }
                OpenState.Broken -> Box(Modifier.align(Alignment.Center)) {
                    EmptyState(s.cantOpen, s.cantOpenBody)
                }
                is OpenState.Ready -> PdfPages(st.session, st.sizes, notes, jumpTo, onJumped = { jumpTo = null }) { openNote = it }
            }
        }
    }

    if (askPassword) {
        TextInputDialog(
            title = s.openWithPassword,
            label = s.password,
            password = true,
            message = if (wrongPw) s.wrongPasswordRetry else s.enterPassword,
            confirm = s.open,
            onConfirm = { openWithPassword(it) },
            onDismiss = { askPassword = false },
        )
    }
    openNote?.let { n ->
        AlertDialog(
            onDismissRequest = { openNote = null },
            title = { Text(n.author.ifBlank { s.comment }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(n.text, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        s.pageOf(n.page + 1, pageCount ?: 1) + if (n.date > 0) "  •  " + formatDate(n.date) else "",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                if (viewOnly) TextButton(onClick = { openNote = null }) { Text(s.done) }
                else TextButton(onClick = { openNote = null; editNote = n }) { Text(s.editComment) }
            },
            dismissButton = {
                if (!viewOnly) Row {
                    TextButton(onClick = { openNote = null; delNote = n }) { Text(s.delete, color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = { openNote = null }) { Text(s.done) }
                }
            },
        )
    }
    editNote?.let { n ->
        CommentDialog(initial = n.text, onDismiss = { editNote = null }, onDelete = null) { t -> editNote = null; changeNote(n, t) }
    }
    delNote?.let { n ->
        ConfirmDialog(
            title = s.deleteComment, text = n.text.take(140), confirm = s.delete, destructive = true,
            onConfirm = { delNote = null; changeNote(n, null) }, onDismiss = { delNote = null },
        )
    }
    if (showList) {
        AlertDialog(
            onDismissRequest = { showList = false },
            title = { Text(s.comments) },
            text = {
                if (notes.isEmpty()) Text(s.noComments) else {
                    LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(notes) { n ->
                            Surface(
                                shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.fillMaxWidth().clickable { showList = false; jumpTo = n.page; openNote = n },
                            ) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                                    NotePin(n.color, Modifier.size(22.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(n.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3)
                                        Text(
                                            s.pageOf(n.page + 1, pageCount ?: 1) + (if (n.author.isNotBlank()) "  •  " + n.author else ""),
                                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showList = false }) { Text(s.done) } },
        )
    }
}

@Composable
private fun NotePin(color: Int, modifier: Modifier) {
    Canvas(modifier) {
        drawIntoCanvas { Painter.drawNoteIcon(it.nativeCanvas, size.width / 2f, size.height / 2f, size.minDimension, color, false) }
    }
}

/**
 * عرض الصفحات: زوم بصباعين حوالين الصوابع، سحب في كل الاتجاهات وانت مكبّر
 * (من أول صفحة لآخر صفحة)، ودبل تاب للتكبير/الرجوع.
 */
@Composable
private fun PdfPages(
    session: PdfSession,
    sizes: List<IntArray>,
    notes: List<NoteInfo>,
    jumpTo: Int?,
    onJumped: () -> Unit,
    onNote: (NoteInfo) -> Unit,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var ox by remember { mutableFloatStateOf(0f) }
    var oy by remember { mutableFloatStateOf(0f) }
    var settled by remember { mutableFloatStateOf(1f) }
    val current by remember { derivedStateOf { listState.firstVisibleItemIndex + 1 } }
    val anim = remember { Animatable(0f) }
    var fling by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(jumpTo) {
        val j = jumpTo ?: return@LaunchedEffect
        scale = 1f; ox = 0f; oy = 0f; settled = 1f
        runCatching { listState.animateScrollToItem(j) }
        onJumped()
    }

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
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 96.dp),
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
                            .background(Color.White),
                        contentAlignment = Alignment.Center,
                    ) {
                        val b = bmp
                        if (b != null) {
                            Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.High)
                        } else {
                            CircularProgressIndicator(color = Color(0xFFCCCCCC))
                        }
                        // التعليقات
                        val bw = constraints.maxWidth.toFloat()
                        val bh = constraints.maxHeight.toFloat()
                        val pin = with(density) { 26.dp.toPx() }
                        notes.filter { it.page == i }.forEach { n ->
                            val px = n.x / sz[0].coerceAtLeast(1) * bw
                            val py = n.y / sz[1].coerceAtLeast(1) * bh
                            Box(
                                Modifier
                                    .align(Alignment.TopStart)
                                    .offset { IntOffset((px - pin / 2).roundToInt(), (py - pin / 2).roundToInt()) }
                                    .size(26.dp)
                                    .graphicsLayer { scaleX = 1f / scale; scaleY = 1f / scale }
                                    .clickable { onNote(n) },
                            ) { NotePin(n.color, Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
            shape = RoundedCornerShape(50),
            color = Color.Black.copy(alpha = 0.65f),
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$current / ${sizes.size}", color = Color.White, style = MaterialTheme.typography.labelLarge)
                if (scale > 1.05f) {
                    Text("   ${(scale * 100).roundToInt()}%", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
