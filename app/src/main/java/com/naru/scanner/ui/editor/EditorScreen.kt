package com.naru.scanner.ui.editor

import com.naru.scanner.pro.Pro
import com.naru.scanner.ui.Routes

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.automirrored.outlined.BrandingWatermark
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.FormatPaint
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.data.Drafts
import com.naru.scanner.data.Library
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.pdf.ImageLoader
import com.naru.scanner.pdf.PdfEditor
import com.naru.scanner.pdf.PdfOps
import com.naru.scanner.pdf.PdfSession
import com.naru.scanner.settings.Prefs
import com.naru.scanner.ui.Tool as AppTool
import com.naru.scanner.ui.common.LeaveDialog
import com.naru.scanner.ui.viewer.ExportSheet
import com.naru.scanner.ui.viewer.SheetAction
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.ui.home.MenuItem
import com.naru.scanner.ui.openResult
import com.naru.scanner.ui.openTool
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

private class Loaded(val session: PdfSession, val doc: EDoc, val firstId: Long, val page: Int = 0)

/** بداية رابط المحرر لما بنفتح مسودة. */
const val DRAFT = "draft:"

/** محرر PDF: كل أدوات التعديل في مكان واحد. */
@Composable
fun EditorScreen(nav: NavHostController, file: File, start: String = "") {
    val s = LocalStr.current
    val ctx = LocalContext.current
    // start = "draft:<id>" يعني بنكمّل مسودة
    val draftId = remember { start.takeIf { it.startsWith(DRAFT) }?.removePrefix(DRAFT) }
    val loaded by produceState<Result<Loaded>?>(null, file.absolutePath) {
        value = runCatching {
            val ses = PdfSession.open(file)
            val sizes = ses.allSizes()
            if (draftId != null) {
                val saved = withContext(Dispatchers.IO) { Drafts.loadEdit(ctx, draftId) }
                if (saved == null || saved.doc.pages.any { it.src >= sizes.size }) { ses.close(); throw IllegalStateException("draft") }
                return@runCatching Loaded(ses, saved.doc, saved.nextId, saved.page)
            }
            val notes = withContext(Dispatchers.IO) { PdfEditor.readNotes(file) }
            var id = 1L
            val pages = sizes.mapIndexed { i, sz -> EPage(id++, i, 0, sz[0].toFloat(), sz[1].toFloat()) }
            val items = notes.mapNotNull { n ->
                val p = pages.getOrNull(n.page) ?: return@mapNotNull null
                EItem(id++, p.key, ItemType.NOTE, n.x, n.y, color = n.color, comment = n.text, author = n.author, date = n.date)
            }
            Loaded(ses, EDoc(pages, items), id)
        }
    }
    DisposableEffect(loaded) {
        val l = loaded?.getOrNull()
        onDispose { l?.session?.close() }
    }
    val l = loaded
    when {
        l == null -> Box(Modifier.fillMaxSize().background(Color(0xFF1E1E22)), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        l.isFailure -> Scaffold(topBar = { NaruTopBar(title = s.tEdit, onBack = { nav.popBackStack() }) }) { pad ->
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { if (draftId != null) EmptyState(s.draftBroken, s.draftChanged) else EmptyState(s.cantOpen, s.cantOpenLocked) }
        }
        else -> {
            val d = l.getOrThrow()
            EditorContent(nav, file, d.session, d.doc, d.firstId, if (draftId != null) "@${d.page}" else start, draftId)
        }
    }
}

private enum class TextTarget { NEW, EDIT }

@Composable
private fun EditorContent(nav: NavHostController, file: File, session: PdfSession, doc0: EDoc, firstId: Long, start: String, draft0: String?) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val state = remember { EditorState(doc0, firstId, startDirty = draft0 != null) }
    val draftId = remember { draft0 ?: Drafts.newId() }
    val styles = remember { ToolStyles() }
    val edit = remember { PanelEdit(state) }
    val vs = remember { ViewState() }
    // start = الأداة اللي تتفتح على طول + رقم الصفحة، مثلاً "sign@2"
    val startTool = remember { start.substringBefore('@') }
    var tool by remember {
        mutableStateOf(
            when (startTool) {
                "redact" -> if (Pro.active) Tool.REDACT else Tool.SELECT
                "text" -> Tool.TEXT
                "mark" -> Tool.MARK
                "pen" -> Tool.PEN
                "note" -> if (Pro.active) Tool.NOTE else Tool.SELECT
                else -> Tool.SELECT
            },
        )
    }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var cur by remember { mutableIntStateOf(start.substringAfter('@', "0").toIntOrNull() ?: 0) }
    val doc = state.doc
    cur = cur.coerceIn(0, doc.pages.size - 1)
    val page = doc.pages[cur]
    val selected = selectedId?.let { id -> doc.items.firstOrNull { it.id == id && it.page == page.key } }

    // نصوص/تعليقات
    var textDlg by remember { mutableStateOf<Triple<TextTarget, Offset, Long>?>(null) }
    var noteDlg by remember { mutableStateOf<Triple<Boolean, Offset, Long>?>(null) }
    var fontFor by remember { mutableStateOf<Long?>(null) } // -1 = أداة النص
    var signOpen by rememberSaveable { mutableStateOf(startTool == "sign") }
    var askSave by remember { mutableStateOf(false) }
    var askDiscard by remember { mutableStateOf(false) }
    var saveFirst by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    LaunchedEffect(page.key, page.rot) { vs.reset() }

    // رسم الصفحة بدقة على قد الزوم
    val level = when {
        vs.zoom < 1.5f -> 1
        vs.zoom < 2.6f -> 2
        else -> 3
    }
    val renderW = (page.wPt * vs.fit * level).roundToInt().coerceIn(200, 2800)
    var bmp by remember { mutableStateOf<Pair<Long, Bitmap>?>(null) }
    LaunchedEffect(page.key, page.src, renderW) {
        if (page.src < 0) { bmp = null; return@LaunchedEffect }
        if (vs.fit <= 0.011f) return@LaunchedEffect
        val b = session.render(page.src, renderW)
        if (b != null) bmp = page.key to b
    }
    val pageBmp = bmp?.takeIf { it.first == page.key }?.second

    fun visibleCenter(): Offset {
        val v = PageView(page, vs, with(density) { 14.dp.toPx() })
        val c = v.toPt(Offset(vs.size.width / 2f, vs.size.height / 2f))
        return Offset(c.x.coerceIn(page.wPt * 0.1f, page.wPt * 0.9f), c.y.coerceIn(page.hPt * 0.1f, page.hPt * 0.9f))
    }

    fun add(item: EItem) {
        state.commit { d -> d.copy(items = d.items + item) }
        selectedId = item.id
    }

    fun placeText(text: String, at: Offset) {
        val base = styles.text.copy(id = state.newId(), page = page.key, text = text, autoH = true)
        val w = min(TextLayouts.naturalWidth(base), page.wPt * 0.92f)
        val sized = base.copy(w = w)
        val h = TextLayouts.contentHeight(sized)
        val x = (at.x - w / 2f).coerceIn(0f, (page.wPt - w).coerceAtLeast(0f))
        add(sized.copy(x = x, y = at.y - h / 2f, h = h))
        tool = Tool.SELECT
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch(Dispatchers.Main) {
            val b = withContext(Dispatchers.IO) { runCatching { ImageLoader.decode(ctx, uri, 2200) }.getOrNull() }
            if (b == null) { ctx.toast(s.cantOpenImage); return@launch }
            val c = visibleCenter()
            val ratio = b.width.toFloat() / b.height.coerceAtLeast(1)
            var w = page.wPt * 0.5f
            var h = w / ratio
            if (h > page.hPt * 0.5f) { h = page.hPt * 0.5f; w = h * ratio }
            add(EItem(state.newId(), page.key, ItemType.IMAGE, c.x - w / 2, c.y - h / 2, w, h, bitmap = b, lockRatio = true))
            tool = Tool.SELECT
        }
    }

    // ملف مفتوح من برّه: أول حفظ بيعمل نسخة في ملفاتك بنفس الاسم (من غير سؤال)
    val external = remember(file) { Library.isExternal(ctx, file) }

    fun save(overwrite: Boolean) {
        saving = true
        scope.launch(Dispatchers.Main) {
            val out = when {
                external -> Library.newFile(ctx, stripPdf(file.name))
                overwrite -> file
                else -> Library.newFile(ctx, stripPdf(file.name) + " - " + s.sufEdited)
            }
            val snapshot = state.doc
            val r = withContext(Dispatchers.IO) { runCatching { PdfEditor.apply(file, out, snapshot) } }
            saving = false
            r.onSuccess {
                state.markSaved()
                ctx.toast(s.changesSaved)
                PublicFolder.syncAsync(ctx)
                // الملف المحفوظ يفتح على نفس الصفحة اللي كنت بتعدّل فيها
                com.naru.scanner.data.FileMeta.setProgress(out.name, cur, snapshot.pages.size)
                // النسخة المعدّلة تفضل في نفس فولدر الأصلي
                com.naru.scanner.data.FileMeta.folder(file.name)?.let { com.naru.scanner.data.FileMeta.setFolder(listOf(out.name), it) }
                nav.openResult(out)
                if (draft0 != null) Drafts.delete(ctx, draft0)
            }.onFailure { ctx.toast(s.problemWith(it.message ?: "")) }
        }
    }

    fun saveDraft() {
        saving = true
        scope.launch(Dispatchers.Main) {
            val snapshot = state.doc
            val r = runCatching {
                val p = snapshot.pages[cur.coerceIn(0, snapshot.pages.size - 1)]
                val base = if (p.src >= 0) session.render(p.src, 320) else null
                withContext(Dispatchers.IO) {
                    val thumb = runCatching { Painter.renderPage(base, p, snapshot.itemsOn(p.key), 320) }.getOrNull()
                    Drafts.saveEdit(ctx, draftId, stripPdf(file.name), file, external, snapshot, state.peekId, cur, thumb)
                }
            }
            saving = false
            r.onSuccess { state.markSaved(); ctx.toast(s.draftSaved); nav.popBackStack() }
                .onFailure { ctx.toast(s.problemWith(it.message ?: "")) }
        }
    }

    // مسودة اتفتحت ومتعدلش فيها حاجة: خروج عادي من غير سؤال
    fun leave() { if (state.dirty && (draft0 == null || state.canUndo)) askDiscard = true else nav.popBackStack() }
    BackHandler { leave() }

    Scaffold(
        topBar = {
            NaruTopBar(title = s.edit, subtitle = stripPdf(file.name), onBack = { leave() }) {
                IconButton(onClick = { state.undo(); selectedId = selectedId?.takeIf { id -> state.doc.items.any { it.id == id } } }, enabled = state.canUndo) {
                    Icon(Icons.AutoMirrored.Outlined.Undo, s.undo)
                }
                IconButton(onClick = { state.redo() }, enabled = state.canRedo) { Icon(Icons.AutoMirrored.Outlined.Redo, s.redo) }
                Button(
                    onClick = { if (external) save(false) else askSave = true }, enabled = state.dirty && !saving,
                    contentPadding = PaddingValues(horizontal = 14.dp), modifier = Modifier.padding(horizontal = 2.dp),
                ) { Text(s.save, fontWeight = FontWeight.Bold) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, s.moreTools) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        fun go(t: AppTool) { menu = false; if (state.dirty) saveFirst = true else nav.openTool(t, file) }
                        if (state.dirty) MenuItem(s.saveDraft, Icons.Outlined.EditNote) { menu = false; saveDraft() }
                        MenuItem(s.tOrganize, Icons.Outlined.ViewModule) { go(AppTool.ORGANIZE) }
                        MenuItem(s.tWatermark, Icons.AutoMirrored.Outlined.BrandingWatermark) { go(AppTool.WATERMARK) }
                        MenuItem(s.tNumbers, Icons.Outlined.FormatListNumbered) { go(AppTool.PAGE_NUMBERS) }
                        MenuItem(s.tSplit, Icons.Outlined.ContentCut) { go(AppTool.SPLIT) }
                        MenuItem(s.tExtract, Icons.Outlined.Collections) { go(AppTool.EXTRACT_IMAGES) }
                        MenuItem(s.compress, Icons.Outlined.UnfoldLess) { go(AppTool.COMPRESS) }
                        MenuItem(s.tProtect, Icons.Outlined.Lock) { go(AppTool.PROTECT) }
                    }
                }
            }
        },
        bottomBar = {
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).navigationBarsPadding()) {
                val panelKey = when {
                    tool == Tool.PAGES -> "pages"
                    selected != null -> "item"
                    else -> "tool-" + tool.name
                }
                AnimatedContent(targetState = panelKey, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "panel") { key ->
                    PanelSurface {
                        when {
                            key == "pages" -> PagesPanel(
                                pages = doc.pages, current = cur,
                                thumb = { p -> if (p.src < 0) null else session.render(p.src, 140) },
                                onSelect = { cur = it; selectedId = null },
                                onRotate = { delta -> state.commit { d -> d.copy(pages = d.pages.map { if (it.key == page.key) it.copy(rot = PdfOps.norm(it.rot + delta)) else it }) } },
                                onMove = { dir ->
                                    val j = cur + dir
                                    if (j in doc.pages.indices) {
                                        state.commit { d -> val l = d.pages.toMutableList(); val t = l[cur]; l[cur] = l[j]; l[j] = t; d.copy(pages = l) }
                                        cur = j
                                    }
                                },
                                onDuplicate = {
                                    val nk = state.newId()
                                    state.commit { d ->
                                        val l = d.pages.toMutableList()
                                        l.add(cur + 1, page.copy(key = nk))
                                        val copies = d.itemsOn(page.key).map { it.copy(id = state.newId(), page = nk) }
                                        d.copy(pages = l, items = d.items + copies)
                                    }
                                    cur += 1
                                },
                                onBlank = {
                                    val nk = state.newId()
                                    val w = if (page.rot % 180 == 0) page.wPt else page.hPt
                                    val h = if (page.rot % 180 == 0) page.hPt else page.wPt
                                    state.commit { d -> val l = d.pages.toMutableList(); l.add(cur + 1, EPage(nk, -1, 0, w, h)); d.copy(pages = l) }
                                    cur += 1
                                },
                                onDelete = {
                                    if (doc.pages.size <= 1) ctx.toast(s.cantDeleteLast) else {
                                        val k = page.key
                                        state.commit { d -> d.copy(pages = d.pages.filter { it.key != k }, items = d.items.filter { it.page != k }) }
                                        cur = cur.coerceAtMost(doc.pages.size - 2)
                                    }
                                },
                            )
                            key == "item" && selected != null -> ItemPanel(
                                item = selected,
                                edit = edit,
                                onEditText = { textDlg = Triple(TextTarget.EDIT, Offset.Zero, selected.id) },
                                onEditComment = { noteDlg = Triple(false, Offset.Zero, selected.id) },
                                onFont = { fontFor = selected.id },
                                onDuplicate = {
                                    val c = selected.copy(id = state.newId(), x = selected.x + 12f, y = selected.y + 12f)
                                    add(c)
                                },
                                onFront = { state.commit { d -> d.copy(items = d.items.filter { it.id != selected.id } + selected) } },
                                onBack = { state.commit { d -> d.copy(items = listOf(selected) + d.items.filter { it.id != selected.id }) } },
                                onDelete = {
                                    state.commit { d -> d.copy(items = d.items.filter { it.id != selected.id }) }
                                    selectedId = null
                                },
                            )
                            else -> ToolPanel(tool, styles, onFont = { fontFor = -1L })
                        }
                    }
                }
                ToolBar(tool) { t ->
                    when {
                        t in PRO_TOOLS && !Pro.active -> nav.navigate(Routes.PRO)
                        t == Tool.SIGN -> { selectedId = null; signOpen = true }
                        t == Tool.IMAGE -> { selectedId = null; pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        else -> { tool = t; selectedId = null }
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(Color(0xFF1E1E22))) {
            EditorCanvas(
                state = state, page = page, bitmap = pageBmp, vs = vs, tool = tool, styles = styles,
                selectedId = selectedId, accent = MaterialTheme.colorScheme.primary,
                onSelect = { selectedId = it },
                onPlace = { t, x, y ->
                    if (t == Tool.TEXT) textDlg = Triple(TextTarget.NEW, Offset(x, y), 0L)
                    else if (t == Tool.NOTE) noteDlg = Triple(true, Offset(x, y), 0L)
                },
                onEditItem = { it ->
                    when (it.type) {
                        ItemType.TEXT -> textDlg = Triple(TextTarget.EDIT, Offset.Zero, it.id)
                        ItemType.NOTE, ItemType.MARK -> noteDlg = Triple(false, Offset.Zero, it.id)
                        else -> Unit
                    }
                },
                onCreated = { selectedId = it.id },
            )
            // رقم الصفحة + التنقل
            Surface(
                color = Color.Black.copy(alpha = 0.62f), shape = RoundedCornerShape(50),
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (cur > 0) { cur--; selectedId = null } }, enabled = cur > 0, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, s.prevPage, tint = Color.White)
                    }
                    Text("${cur + 1} / ${doc.pages.size}", color = Color.White, style = MaterialTheme.typography.labelLarge.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr))
                    IconButton(onClick = { if (cur < doc.pages.size - 1) { cur++; selectedId = null } }, enabled = cur < doc.pages.size - 1, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, s.nextPage, tint = Color.White)
                    }
                }
            }
            if (vs.zoom > 1.05f) {
                Surface(
                    color = Color.Black.copy(alpha = 0.62f), shape = RoundedCornerShape(50),
                    modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
                    onClick = { vs.reset() },
                ) {
                    Text(
                        "${(vs.zoom * 100).roundToInt()}%  ·  ${s.fitPage}", color = Color.White, style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }

    // ───── الحوارات ─────
    textDlg?.let { (target, at, id) ->
        val existing = if (target == TextTarget.EDIT) doc.items.firstOrNull { it.id == id } else null
        TextEditDialog(
            initial = existing?.text ?: "",
            title = if (existing != null) s.editText else s.addText,
            fontId = existing?.font ?: styles.text.font,
            onDismiss = { textDlg = null },
            onDone = { t ->
                textDlg = null
                if (existing != null) edit.set(existing.id) { it.copy(text = t) } else placeText(t, at)
            },
        )
    }
    noteDlg?.let { (isNew, at, id) ->
        val existing = if (!isNew) doc.items.firstOrNull { it.id == id } else null
        CommentDialog(
            initial = existing?.comment ?: "",
            onDismiss = { noteDlg = null },
            onDelete = if (existing?.type == ItemType.NOTE) ({
                noteDlg = null
                state.commit { d -> d.copy(items = d.items.filter { it.id != id }) }
                selectedId = null
            }) else null,
            onDone = { t ->
                noteDlg = null
                if (existing != null) {
                    state.updateItem(existing.id) { it.copy(comment = t, author = Prefs.author, date = System.currentTimeMillis()) }
                } else {
                    add(EItem(state.newId(), page.key, ItemType.NOTE, at.x, at.y, color = styles.noteColor, comment = t, author = Prefs.author, date = System.currentTimeMillis()))
                    tool = Tool.SELECT
                }
            },
        )
    }
    fontFor?.let { target ->
        val cur0 = if (target == -1L) styles.text.font else doc.items.firstOrNull { it.id == target }?.font ?: styles.text.font
        val sample = if (target == -1L) "" else doc.items.firstOrNull { it.id == target }?.text?.lineSequence()?.firstOrNull()?.take(24) ?: ""
        FontPickerDialog(
            selected = cur0, sample = sample,
            onDismiss = { fontFor = null },
            onPro = { fontFor = null; nav.navigate(Routes.PRO) },
            onPick = { f ->
                Prefs.putString("edFont", f)
                if (target == -1L) styles.text = styles.text.copy(font = f) else edit.set(target) { it.copy(font = f) }
                styles.text = styles.text.copy(font = f)
            },
        )
    }
    if (signOpen) {
        SignatureSheet(
            onDismiss = { signOpen = false },
            onDone = { r ->
                signOpen = false
                val c = visibleCenter()
                when (r) {
                    is SignResult.Drawn -> {
                        var w = page.wPt * 0.32f
                        var h = w / r.aspect.coerceAtLeast(0.05f)
                        if (h > page.hPt * 0.16f) { h = page.hPt * 0.16f; w = h * r.aspect }
                        add(
                            EItem(
                                state.newId(), page.key, ItemType.SIGN, c.x - w / 2, c.y - h / 2, w, h,
                                color = r.color, stroke = (r.strokeRel * w).coerceIn(0.6f, 8f), strokes = r.strokes,
                            ),
                        )
                    }
                    is SignResult.Typed -> {
                        val base = EItem(state.newId(), page.key, ItemType.TEXT, 0f, 0f, color = r.color, font = r.font, size = 26f, text = r.text)
                        val w = min(TextLayouts.naturalWidth(base), page.wPt * 0.9f)
                        val sized = base.copy(w = w)
                        val h = TextLayouts.contentHeight(sized)
                        add(sized.copy(x = c.x - w / 2, y = c.y - h / 2, h = h))
                    }
                }
                tool = Tool.SELECT
            },
        )
    }
    if (askSave) {
        ExportSheet(
            s.saveChanges,
            listOf(
                SheetAction(s.newCopy, Icons.Outlined.FileCopy, Color(0xFF2F7BFF)) { askSave = false; save(false) } to s.newCopySub,
                SheetAction(s.replaceOriginal, Icons.Outlined.Sync, Color(0xFFEF4444)) { askSave = false; save(Library.isInLibrary(ctx, file)) } to s.replaceOriginalSub,
                SheetAction(s.saveDraft, Icons.Outlined.EditNote, Color(0xFFF2A900)) { askSave = false; saveDraft() } to s.saveDraftEditSub,
            ),
            onDismiss = { askSave = false },
            note = if (doc.items.any { it.secure }) s.saveRedactBody else null,
        )
    }
    if (askDiscard) {
        LeaveDialog(
            title = s.discardTitle, text = s.leaveEditBody,
            onDraft = { askDiscard = false; saveDraft() },
            onDiscard = { askDiscard = false; nav.popBackStack() },
            onDismiss = { askDiscard = false },
        )
    }
    if (saveFirst) {
        AlertDialog(
            onDismissRequest = { saveFirst = false },
            title = { Text(s.saveFirst) },
            text = { Text(s.saveFirstBody) },
            confirmButton = { TextButton(onClick = { saveFirst = false; if (external) save(false) else askSave = true }) { Text(s.save) } },
            dismissButton = { TextButton(onClick = { saveFirst = false }) { Text(s.cancel) } },
        )
    }
    if (saving) ProgressDialog(s.saving, null)
}

/** أدوات التعديل المتقدمة (Pro). */
private val PRO_TOOLS = setOf(Tool.SHAPE, Tool.NOTE, Tool.COVER, Tool.REDACT)

@Composable
private fun ToolBar(selected: Tool, onPick: (Tool) -> Unit) {
    val s = LocalStr.current
    val tools = listOf(
        Triple(Tool.SELECT, s.toolSelect, Icons.Outlined.TouchApp),
        Triple(Tool.TEXT, s.toolText, Icons.Outlined.TextFields),
        Triple(Tool.SIGN, s.toolSign, Icons.Outlined.Gesture),
        Triple(Tool.PEN, s.toolPen, Icons.Outlined.Edit),
        Triple(Tool.SHAPE, s.toolShape, Icons.Outlined.Category),
        Triple(Tool.MARK, s.toolMark, Icons.Outlined.BorderColor),
        Triple(Tool.NOTE, s.toolNote, Icons.Outlined.ChatBubbleOutline),
        Triple(Tool.IMAGE, s.toolImage, Icons.Outlined.Image),
        Triple(Tool.COVER, s.toolCover, Icons.Outlined.FormatPaint),
        Triple(Tool.REDACT, s.toolRedact, Icons.Outlined.VisibilityOff),
        Triple(Tool.PAGES, s.toolPages, Icons.Outlined.Layers),
    )
    // الأداة المختارة لازم تبقى ظاهرة (مثلاً لما المحرر يفتح على "إخفاء نهائي")
    val scroll = rememberScrollState()
    val step = with(LocalDensity.current) { 68.dp.toPx() }
    LaunchedEffect(selected) {
        val i = tools.indexOfFirst { it.first == selected }
        if (i >= 4 || scroll.value > i * step) scroll.animateScrollTo(((i - 2) * step).roundToInt().coerceAtLeast(0))
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 6.dp, vertical = 4.dp)) {
        tools.forEach { (t, label, icon) ->
            ToolChip(icon = { c -> Icon(icon, label, tint = c) }, label = label, selected = selected == t, locked = t in PRO_TOOLS && !Pro.active) { onPick(t) }
        }
    }
    Spacer(Modifier.width(1.dp))
}
