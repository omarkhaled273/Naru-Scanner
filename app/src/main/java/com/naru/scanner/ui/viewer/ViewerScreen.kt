package com.naru.scanner.ui.viewer

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.BorderColor
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Gesture
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.LibraryAdd
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Print
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.TextSnippet
import androidx.compose.material.icons.outlined.ViewModule
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.data.FileMeta
import com.naru.scanner.data.Library
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.data.Vault
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.ocr.Ocr
import com.naru.scanner.ocr.OcrLang
import com.naru.scanner.pdf.NoteInfo
import com.naru.scanner.pdf.PdfEditor
import com.naru.scanner.pdf.PdfOps
import com.naru.scanner.pdf.PdfSession
import com.naru.scanner.pdf.PdfText
import com.naru.scanner.pdf.TextCache
import com.naru.scanner.pdf.TextHit
import com.naru.scanner.pdf.TextPage
import com.naru.scanner.pro.Pro
import com.naru.scanner.settings.Prefs
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.Tool
import com.naru.scanner.ui.common.ConfirmDialog
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.common.ProBadge
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.ui.common.TextInputDialog
import com.naru.scanner.ui.editor.CommentDialog
import com.naru.scanner.ui.files.SecureWindow
import com.naru.scanner.ui.openTool
import com.naru.scanner.util.copyFileToUri
import com.naru.scanner.util.findActivity
import com.naru.scanner.util.formatDate
import com.naru.scanner.util.printPdf
import com.naru.scanner.util.shareFiles
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface OpenState {
    data object Loading : OpenState
    class Ready(val session: PdfSession, val sizes: List<IntArray>) : OpenState
    data object Locked : OpenState
    data object Broken : OpenState
}

private enum class Sheet { NONE, TOOLS, PAGES, EXPORT }

/** البحث جوه الملف: بيقرا طبقة النص، ولو الملف صور بيعرض يقرا الكلام من الصورة. */
private class Finder(private val file: File) {
    var pages by mutableStateOf<List<TextPage?>?>(null)
    var hits by mutableStateOf<List<TextHit>>(emptyList())
    var active by mutableIntStateOf(0)
    var reading by mutableStateOf<Pair<Int, Int>?>(null)
    var usedOcr by mutableStateOf(false)
    /** الكلمة اللي نتايجها ظاهرة دلوقتي. */
    var searched by mutableStateOf("")

    /** فيه صفحات صور من غير نص. */
    val needsOcr: Boolean get() = !usedOcr && pages?.any { (it?.letters ?: 0) < 12 } == true

    suspend fun load(ctx: android.content.Context, ocr: Boolean) {
        TextCache.get(file, true)?.let { pages = it; usedOcr = true; return }
        if (!ocr) TextCache.get(file, false)?.let { pages = it; return }
        val list = ArrayList<TextPage?>()
        try {
            Ocr.readFile(ctx, file, OcrLang.BOTH, forceOcr = false, allowOcr = ocr) { i, n, p ->
                withContext(Dispatchers.Main) { list.add(p); if (ocr) reading = (i + 1) to n }
            }
        } finally {
            reading = null
        }
        pages = list
        usedOcr = ocr
        TextCache.put(file, list, ocr)
    }
}

@Composable
fun ViewerScreen(nav: NavHostController, file: File) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    var sheet by remember { mutableStateOf(Sheet.NONE) }
    var version by remember { mutableIntStateOf(0) }
    var openNote by remember { mutableStateOf<NoteInfo?>(null) }
    var editNote by remember { mutableStateOf<NoteInfo?>(null) }
    var delNote by remember { mutableStateOf<NoteInfo?>(null) }
    var showList by remember { mutableStateOf(false) }
    var jump by remember { mutableStateOf<Jump?>(null) }
    var askPassword by remember { mutableStateOf(false) }
    var wrongPw by remember { mutableStateOf(false) }
    var keeping by remember { mutableStateOf(false) }
    var toVault by remember { mutableStateOf(false) }
    // نسخة متفكّة بكلمة السر = للعرض بس. المشاركة والحفظ بيبقوا للملف الأصلي المحمي (عمرها ما تطلع من غير باسورد)
    val viewOnly = remember(file) { Library.isViewOnly(ctx, file) }
    val source = remember(file) { if (viewOnly) Library.viewSource(file) else file }
    // ملف من برّه (نسخة مؤقتة): مش في ملفاتك
    val external = remember(file) { source != null && Library.isExternal(ctx, source) }
    // ملف من الخزنة: أول ما الخزنة تتقفل الشاشة دي بتتقفل معاها
    val fromVault = remember(file) { Vault.isOpened(ctx, file) }
    SecureWindow(fromVault)
    if (fromVault) LaunchedEffect(Vault.unlocked) { if (!Vault.unlocked) withContext(Dispatchers.Main) { nav.popBackStack() } }

    // القراءة: آخر صفحة + العلامات (ملفات الخزنة والمحمية مابنسجّلش عنها حاجة)
    val track = !viewOnly
    val startPage = remember(file) { if (track) FileMeta.progress(file.name)?.page ?: 0 else 0 }
    var page by rememberSaveable(file.absolutePath) { mutableIntStateOf(startPage) }
    val marks = remember(file, FileMeta.version) { if (track) FileMeta.bookmarks(file.name) else emptySet() }

    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val finder = remember(file, version) { Finder(file) }
    var ocrJob by remember { mutableStateOf<Job?>(null) }

    fun keep() {
        keeping = true
        scope.launch(Dispatchers.Main) {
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
        scope.launch(Dispatchers.Main) {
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
        if (uri != null) scope.launch(Dispatchers.Main) {
            val src = source
            val ok = src != null && withContext(Dispatchers.IO) { runCatching { ctx.copyFileToUri(src, uri) }.isSuccess }
            ctx.toast(if (ok) s.savedToDevice else s.cantSave)
        }
    }

    fun changeNote(n: NoteInfo, text: String?) {
        scope.launch(Dispatchers.Main) {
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

    val ready = state as? OpenState.Ready
    val pageCount = ready?.session?.pageCount

    LaunchedEffect(page, pageCount) {
        val n = pageCount ?: return@LaunchedEffect
        delay(700)
        if (track) FileMeta.setProgress(file.name, page.coerceIn(0, n - 1), n)
    }
    // البحث
    LaunchedEffect(searching, finder) {
        if (searching && finder.pages == null) runCatching { finder.load(ctx, false) }
    }
    LaunchedEffect(query, finder.pages, searching) {
        val pages = finder.pages
        if (!searching || pages == null || query.isBlank()) { finder.hits = emptyList(); return@LaunchedEffect }
        delay(220)
        val r = withContext(Dispatchers.Default) { PdfText.find(pages, query) }
        finder.hits = r
        finder.searched = query
        // أول نتيجة من الصفحة اللي واقف عندها
        val i = r.indexOfFirst { it.page >= page }.coerceAtLeast(0)
        finder.active = i
        r.getOrNull(i)?.let { jump = Jump(it.page, it.rects.firstOrNull()?.get(1)) }
    }
    fun step(d: Int) {
        val n = finder.hits.size
        if (n == 0) return
        finder.active = (finder.active + d + n) % n
        val h = finder.hits[finder.active]
        jump = Jump(h.page, h.rects.firstOrNull()?.get(1))
    }
    fun closeSearch() { searching = false; query = ""; ocrJob?.cancel() }
    BackHandler(enabled = searching) { closeSearch() }

    fun open(route: String) { sheet = Sheet.NONE; nav.navigate(route) }
    fun edit(start: String) = open(Routes.edit(file, if (start.isEmpty()) "@$page" else "$start@$page"))
    fun tool(t: Tool) { sheet = Sheet.NONE; nav.openTool(t, file) }

    Scaffold(
        topBar = {
            if (searching) SearchBar(query, { query = it }, finder, onStep = { step(it) }, onClose = { closeSearch() })
            else NaruTopBar(
                title = stripPdf(file.name),
                subtitle = pageCount?.let { s.pages(it) + if (viewOnly) "  •  " + s.viewOnly else "" },
                onBack = { nav.popBackStack() },
            ) {
                // أيقونات أصغر شوية عشان اسم الملف ياخد مساحته
                val small = Modifier.size(42.dp)
                if (ready != null) {
                    IconButton(modifier = small, onClick = { searching = true }) { Icon(Icons.Outlined.Search, s.vSearch) }
                    IconButton(modifier = small, onClick = { Prefs.night = !Prefs.night }) { Icon(if (Prefs.night) Icons.Outlined.LightMode else Icons.Outlined.DarkMode, s.vNight) }
                    if (track) IconButton(modifier = small, onClick = {
                        val on = FileMeta.toggleBookmark(file.name, page)
                        ctx.toast(if (on) s.vBookmarkOn else s.vBookmarkOff)
                    }) {
                        val on = page in marks
                        Icon(if (on) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder, s.vBookmark, tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                }
                source?.let { src -> IconButton(modifier = small, onClick = { ctx.shareFiles(listOf(src)) }) { Icon(Icons.Outlined.Share, s.share) } }
            }
        },
        bottomBar = {
            if (ready != null && !searching) Surface(color = MaterialTheme.colorScheme.surfaceContainer, shadowElevation = 10.dp) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    BarItem(s.vPages, Icons.Outlined.ViewModule, Modifier.weight(1f)) { sheet = Sheet.PAGES }
                    if (viewOnly) {
                        BarItem(s.vSearch, Icons.Outlined.Search, Modifier.weight(1f)) { searching = true }
                        if (source != null) {
                            BarItem(s.saveToDevice, Icons.Outlined.SaveAlt, Modifier.weight(1f)) { exportLauncher.launch(source.name) }
                            BarItem(s.tUnlock, Icons.Outlined.LockOpen, Modifier.weight(1f)) { nav.openTool(Tool.UNLOCK, source) }
                        }
                    } else {
                        BarItem(s.vSign, Icons.Outlined.Gesture, Modifier.weight(1f)) { edit("sign") }
                        BarItem(s.edit, Icons.Outlined.Edit, Modifier.weight(1f)) { edit("") }
                        BarItem(s.vMore, Icons.Outlined.Widgets, Modifier.weight(1f)) { sheet = Sheet.TOOLS }
                        BarItem(s.vExport, Icons.Outlined.IosShare, Modifier.weight(1f), accent = true) { sheet = Sheet.EXPORT }
                    }
                }
            }
        },
        floatingActionButton = {
            if (ready != null && external && !searching) ExtendedFloatingActionButton(
                onClick = { if (!keeping) keep() },
                icon = { Icon(Icons.Outlined.LibraryAdd, null) },
                text = { Text(s.saveToFiles, fontWeight = FontWeight.Bold) },
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(bottom = 52.dp).testTag("keepFile"),
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(if (Prefs.night) Color(0xFF0C0C0E) else Color(0xFF1E1E22))) {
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
                is OpenState.Ready -> PdfPages(
                    st.session, st.sizes, notes, Prefs.night, finder.hits, finder.active, marks, page, jump,
                    onJumped = { jump = null }, onPage = { page = it }, onPages = { sheet = Sheet.PAGES }, onNote = { openNote = it },
                )
            }
            // عدد التعليقات
            if (ready != null && notes.isNotEmpty() && !searching) Surface(
                onClick = { showList = true }, shape = RoundedCornerShape(50), color = Color(0xE6202024),
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.ChatBubbleOutline, s.comments, Modifier.size(17.dp), tint = Color.White)
                    Text(" ${notes.size}", color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
            // الملف صور: نعرض نقرا الكلام عشان البحث يشتغل
            if (searching && (finder.needsOcr || finder.reading != null)) Surface(
                shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp,
                modifier = Modifier.align(Alignment.TopCenter).padding(12.dp).fillMaxWidth(),
            ) {
                val r = finder.reading
                Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (r == null) s.vNoText else s.vReading(r.first.coerceAtLeast(1), r.second), style = MaterialTheme.typography.bodyMedium)
                        if (r != null) LinearProgressIndicator(progress = { r.first.toFloat() / r.second }, modifier = Modifier.fillMaxWidth())
                    }
                    if (r == null) TextButton(onClick = {
                        ocrJob = scope.launch(Dispatchers.Main) {
                            finder.reading = 0 to (pageCount ?: 1)
                            runCatching { finder.load(ctx, true) }.onFailure { if (it !is kotlinx.coroutines.CancellationException) ctx.toast(s.problemWith(it.message ?: "")) }
                            finder.reading = null
                        }
                    }) { Text(s.vReadText, fontWeight = FontWeight.Bold) }
                    else TextButton(onClick = { ocrJob?.cancel() }) { Text(s.cancel) }
                }
            }
        }
    }

    // ───── اللوحات ─────
    if (ready != null) when (sheet) {
        Sheet.PAGES -> PagesSheet(ready.session, page, marks, Prefs.night, onPick = { sheet = Sheet.NONE; jump = Jump(it, smooth = false) }, onDismiss = { sheet = Sheet.NONE })
        Sheet.TOOLS -> {
            fun t(x: Tool) = SheetAction(x.title(s), x.icon, x.tint, x.pro) { tool(x) }
            ToolsSheet(
                listOf(
                    s.vRead to listOf(
                        SheetAction(s.vSearch, Icons.Outlined.Search, Color(0xFF2F7BFF)) { sheet = Sheet.NONE; searching = true },
                        t(Tool.EXTRACT_TEXT),
                        SheetAction(s.comments, Icons.Outlined.ChatBubbleOutline, Color(0xFFF2A900)) { sheet = Sheet.NONE; showList = true },
                    ),
                    s.catEdit to listOf(
                        SheetAction(s.addText, Icons.Outlined.TextFields, Color(0xFFFF5C8A)) { edit("text") },
                        SheetAction(s.tSign, Icons.Outlined.Gesture, Color(0xFF6E7BFF)) { edit("sign") },
                        SheetAction(s.toolMark, Icons.Outlined.BorderColor, Color(0xFFF2A900)) { edit("mark") },
                        SheetAction(Tool.REDACT.title(s), Tool.REDACT.icon, Tool.REDACT.tint, true) { if (Pro.active) edit("redact") else open(Routes.PRO) },
                        t(Tool.FILL_FORM), t(Tool.SHADOWS), t(Tool.WATERMARK), t(Tool.PAGE_NUMBERS),
                    ),
                    s.catOrganize to listOf(t(Tool.ORGANIZE), t(Tool.SPLIT), t(Tool.COMPRESS), t(Tool.SUGGEST_NAME)),
                    s.catConvert to listOf(t(Tool.PDF_TO_IMAGES), t(Tool.EXTRACT_IMAGES), t(Tool.SEARCHABLE)),
                    s.catSecure to listOfNotNull(
                        t(Tool.PROTECT),
                        if (!external) SheetAction(s.vMoveToVault, Icons.Outlined.Shield, Color(0xFF2F7BFF), true) {
                            sheet = Sheet.NONE
                            when {
                                !Pro.active -> nav.navigate(Routes.PRO)
                                !Vault.hasPin(ctx) -> { ctx.toast(s.vaultNeedPin); nav.navigate(Routes.VAULT) }
                                else -> toVault = true
                            }
                        } else null,
                    ),
                ),
                onDismiss = { sheet = Sheet.NONE },
            )
        }
        Sheet.EXPORT -> ExportSheet(
            s.vExport,
            listOf(
                SheetAction(s.vSavePhone, Icons.Outlined.SaveAlt, Color(0xFF12B886)) { sheet = Sheet.NONE; exportLauncher.launch(file.name) } to s.vSavePhoneSub,
                SheetAction(s.share, Icons.Outlined.Share, Color(0xFF2F7BFF)) { sheet = Sheet.NONE; ctx.shareFiles(listOf(file)) } to s.vShareSub,
                SheetAction(s.vPrint, Icons.Outlined.Print, Color(0xFF6E7BFF)) {
                    sheet = Sheet.NONE
                    runCatching { printPdf(ctx.findActivity() ?: ctx, file, stripPdf(file.name), pageCount ?: 0) }.onFailure { ctx.toast(s.vPrintFail) }
                } to s.vPrintSub,
                SheetAction(s.toImages, Icons.Outlined.Image, Color(0xFF8B5CF6)) { tool(Tool.PDF_TO_IMAGES) } to s.vImagesSub,
                SheetAction(s.tText, Icons.Outlined.TextSnippet, Color(0xFF22C3EE)) { tool(Tool.EXTRACT_TEXT) } to s.tTextSub,
                SheetAction(s.tProtect, Icons.Outlined.Lock, Color(0xFFEF4444), true) { tool(Tool.PROTECT) } to s.tProtectSub,
            ),
            onDismiss = { sheet = Sheet.NONE },
        )
        Sheet.NONE -> Unit
    }
    if (toVault) {
        LaunchedEffect(Unit) {
            val ok = withContext(Dispatchers.IO) { runCatching { Vault.add(ctx, file) }.getOrDefault(false) }
            withContext(Dispatchers.Main) {
                toVault = false
                ctx.toast(if (ok) s.vaultAdded(1) else s.vaultAddFail)
                if (ok) { PublicFolder.syncAsync(ctx); nav.popBackStack() }
            }
        }
        ProgressDialog(s.working, null)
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
                                modifier = Modifier.fillMaxWidth().clickable { showList = false; jump = Jump(n.page); openNote = n },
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
private fun BarItem(label: String, icon: ImageVector, modifier: Modifier, accent: Boolean = false, onClick: () -> Unit) {
    val c = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, null, tint = c, modifier = Modifier.size(23.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = c, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, finder: Finder, onStep: (Int) -> Unit, onClose: () -> Unit) {
    val s = LocalStr.current
    val focus = remember { FocusRequester() }
    val kb = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Surface(color = MaterialTheme.colorScheme.background) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, s.back) }
            TextField(
                value = query, onValueChange = onQuery, singleLine = true, placeholder = { Text(s.vSearch) },
                shape = RoundedCornerShape(50),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { kb?.hide(); onStep(0) }),
                trailingIcon = if (query.isEmpty()) null else ({ IconButton(onClick = { onQuery("") }) { Icon(Icons.Outlined.Close, s.clear) } }),
                modifier = Modifier.weight(1f).focusRequester(focus).testTag("searchField"),
            )
            val n = finder.hits.size
            if (query.isNotBlank() && finder.searched == query) Text(
                if (n == 0) s.vNoMatch else s.vMatch(finder.active + 1, n), style = MaterialTheme.typography.labelMedium.copy(textDirection = if (n == 0) TextDirection.Content else TextDirection.Ltr), fontWeight = FontWeight.Bold,
                color = if (n == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 6.dp).testTag("matchCount"),
            )
            IconButton(onClick = { kb?.hide(); onStep(-1) }, enabled = n > 0, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.KeyboardArrowUp, s.vPrevMatch) }
            IconButton(onClick = { kb?.hide(); onStep(1) }, enabled = n > 0, modifier = Modifier.size(40.dp)) { Icon(Icons.Outlined.KeyboardArrowDown, s.vNextMatch) }
        }
    }
}
