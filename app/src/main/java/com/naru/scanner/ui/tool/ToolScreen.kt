package com.naru.scanner.ui.tool

import android.Manifest
import com.naru.scanner.i18n.LocalStr
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.pdf.ImageLoader
import com.naru.scanner.pdf.PasswordRequired
import com.naru.scanner.pdf.Thumb
import com.naru.scanner.pdf.UserError
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.Tool
import com.naru.scanner.ui.common.DocPicker
import com.naru.scanner.ui.common.DocThumb
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.ui.common.SectionCard
import com.naru.scanner.ui.common.TextInputDialog
import com.naru.scanner.ui.openResult
import com.naru.scanner.util.MediaSaver
import com.naru.scanner.util.formatSize
import com.naru.scanner.util.shareFiles
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class InputKind { PDF, MULTI_PDF, IMAGES, NONE }

private val Tool.input: InputKind
    get() = when (this) {
        Tool.MERGE -> InputKind.MULTI_PDF
        Tool.IMAGES_TO_PDF, Tool.PHOTOS_A4 -> InputKind.IMAGES
        Tool.SCAN, Tool.ID_CARD, Tool.VAULT, Tool.TRASH, Tool.FIND_PDFS -> InputKind.NONE
        else -> InputKind.PDF
    }

/** ملفات جاية جاهزة للأداة (مثلاً دمج الملفات المحددة من المستندات). */
object ToolPrefill {
    private var files: List<File> = emptyList()
    fun set(f: List<File>) { files = f }
    fun take(): List<File> = files.also { files = emptyList() }
}

@Composable
fun ToolScreen(nav: NavHostController, tool: Tool, initial: File?) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()

    val prefill = remember { ToolPrefill.take() }
    val inputs = remember { mutableStateListOf<File>().apply { if (prefill.isNotEmpty()) addAll(prefill) else if (initial != null) add(initial) } }
    val images = remember { mutableStateListOf<Uri>() }
    var picking by remember { mutableStateOf(initial == null && prefill.isEmpty() && (tool.input == InputKind.PDF || tool.input == InputKind.MULTI_PDF)) }
    var addingMore by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Float?>(null) }
    var result by remember { mutableStateOf<ToolResult?>(null) }
    var password by remember { mutableStateOf<String?>(null) }
    var askPassword by remember { mutableStateOf(false) }
    val opts = remember { ToolOptions(tool) }

    // ترتيب الصفحات والكتابة ليهم شاشة خاصة: بعد اختيار الملف نروح لها
    LaunchedEffect(inputs.size, picking) {
        val f = inputs.firstOrNull()
        val route = f?.let { Routes.own(tool, it) }
        if (!picking && route != null) {
            val current = nav.currentBackStackEntry?.destination?.route
            nav.navigate(route) { if (current != null) popUpTo(current) { inclusive = true } }
        }
    }

    val pickImages = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(100)) { uris ->
        images.addAll(uris.filter { it !in images })
        result = null
    }

    fun onPasswordProblem() {
        when (tool) {
            Tool.UNLOCK -> ctx.toast(s.wrongPassword)
            Tool.MERGE -> ctx.toast(s.mergeLocked)
            else -> askPassword = true
        }
    }

    fun start() {
        result = null
        running = true
        progress = null
        scope.launch(Dispatchers.Main) {
            try {
                val r = withContext(Dispatchers.IO) {
                    execute(ctx, tool, inputs.toList(), images.toList(), opts, password) { d, t ->
                        progress = if (t > 0) d.toFloat() / t else null
                    }
                }
                result = r
                PublicFolder.syncAsync(ctx)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PasswordRequired) {
                onPasswordProblem()
            } catch (e: InvalidPasswordException) {
                onPasswordProblem()
            } catch (e: UserError) {
                ctx.toast(e.message ?: "")
            } catch (e: OutOfMemoryError) {
                ctx.toast(s.tooBig)
            } catch (e: Throwable) {
                ctx.toast(s.problemWith(e.message ?: e.javaClass.simpleName))
            } finally {
                running = false
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) start() else ctx.toast(s.needStorage)
    }

    fun run() {
        val savesImages = tool == Tool.EXTRACT_IMAGES || tool == Tool.PDF_TO_IMAGES
        if (savesImages && MediaSaver.needsLegacyPermission(ctx)) {
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            start()
        }
    }

    BackHandler(enabled = picking && (inputs.isNotEmpty() || addingMore)) {
        picking = false
        addingMore = false
    }

    Scaffold(
        topBar = { NaruTopBar(title = tool.title(s), subtitle = tool.subtitle(s), onBack = { nav.popBackStack() }) },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            if (tool.input == InputKind.NONE) {
                EmptyState(tool.title(s), s.useScanButton)
            } else if (picking) {
                DocPicker(
                    multi = tool.input == InputKind.MULTI_PDF,
                    hint = if (tool.input == InputKind.MULTI_PDF) s.pickPdfs else s.pickPdf,
                    onPicked = { files ->
                        if (!addingMore) inputs.clear()
                        files.forEach { if (it !in inputs) inputs.add(it) }
                        picking = false
                        addingMore = false
                        result = null
                    },
                )
            } else {
                val scroll = rememberScrollState()
                LaunchedEffect(result) {
                    if (result != null) scroll.animateScrollTo(scroll.maxValue)
                }
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    when (tool.input) {
                        InputKind.PDF -> inputs.firstOrNull()?.let { f ->
                            SinglePdfCard(f, onChange = { picking = true }) { opts.pageCount = it.pages; opts.locked = it.locked }
                        }
                        InputKind.MULTI_PDF -> MultiPdfCard(inputs, onAdd = { addingMore = true; picking = true })
                        InputKind.IMAGES -> ImagesCard(images) {
                            pickImages.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                        InputKind.NONE -> {}
                    }

                    if (tool == Tool.SHADOWS) inputs.firstOrNull()?.let { ShadowPreview(it, password, opts) }
                    ToolOptionsUI(tool, opts)

                    val ready = when (tool.input) {
                        InputKind.PDF -> inputs.isNotEmpty()
                        InputKind.MULTI_PDF -> inputs.size >= 2
                        InputKind.IMAGES -> images.isNotEmpty()
                        InputKind.NONE -> false
                    }
                    Button(
                        onClick = { run() },
                        enabled = ready && !running,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) { Text(opts.actionLabel(s), fontWeight = FontWeight.Bold) }

                    result?.let { r -> ResultCard(r, nav) }
                    Box(Modifier.height(24.dp))
                }
            }
        }
    }

    if (running) ProgressDialog(s.working, progress, progress?.let { "${(it * 100).toInt()}%" })
    if (askPassword) {
        TextInputDialog(
            title = s.filePassword,
            message = if (password == null) s.enterPassword else s.wrongPasswordRetry,
            label = s.password,
            password = true,
            confirm = s.openBtn,
            onConfirm = { pw ->
                askPassword = false
                password = pw
                run()
            },
            onDismiss = { askPassword = false },
        )
    }
}

@Composable
private fun SinglePdfCard(f: File, onChange: () -> Unit, onInfo: (Thumb) -> Unit) {
    val s = LocalStr.current
    var info by remember { mutableStateOf<Thumb?>(null) }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DocThumb(f, Modifier.size(52.dp, 68.dp)) { info = it; onInfo(it) }
            HGap(12)
            Column(Modifier.weight(1f)) {
                Text(stripPdf(f.name), maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                val t = info
                val line = when {
                    t == null -> formatSize(f.length())
                    t.locked -> s.lockedSize + " • " + formatSize(f.length())
                    else -> s.pages(t.pages) + " • " + formatSize(f.length())
                }
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            TextButton(onClick = onChange) { Text(s.change) }
        }
    }
}

@Composable
private fun MultiPdfCard(files: MutableList<File>, onAdd: () -> Unit) {
    val s = LocalStr.current
    SectionCard(title = s.filesToMerge(files.size)) {
        files.forEachIndexed { i, f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", Modifier.padding(end = 8.dp), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                DocThumb(f, Modifier.size(36.dp, 48.dp))
                HGap(10)
                Text(stripPdf(f.name), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { if (i > 0) { val t = files[i]; files[i] = files[i - 1]; files[i - 1] = t } }, enabled = i > 0) {
                    Icon(Icons.Outlined.KeyboardArrowUp, s.moveUp)
                }
                IconButton(onClick = { if (i < files.size - 1) { val t = files[i]; files[i] = files[i + 1]; files[i + 1] = t } }, enabled = i < files.size - 1) {
                    Icon(Icons.Outlined.KeyboardArrowDown, s.moveDown)
                }
                IconButton(onClick = { files.removeAt(i) }) { Icon(Icons.Outlined.Close, s.remove) }
            }
        }
        if (files.size < 2) {
            Text(s.needTwo, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Add, null); HGap(6); Text(s.addFiles)
        }
    }
}

@Composable
private fun ImagesCard(images: MutableList<Uri>, onAdd: () -> Unit) {
    val s = LocalStr.current
    SectionCard(title = if (images.isEmpty()) s.images else s.imagesN(images.size)) {
        if (images.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                itemsIndexed(images, key = { _, u -> u.toString() }) { i, uri ->
                    ImageThumb(uri, i + 1) { images.remove(uri) }
                }
            }
        }
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Add, null); HGap(6); Text(if (images.isEmpty()) s.pickImages else s.addImages)
        }
    }
}

@Composable
private fun ImageThumb(uri: Uri, n: Int, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val bmp by produceState<android.graphics.Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { ImageLoader.decode(ctx, uri, 300) }.getOrNull() }
    }
    Box(Modifier.size(84.dp, 110.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF2A2A2F))) {
        val b = bmp
        if (b != null) {
            Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            CircularProgressIndicator(Modifier.size(18.dp).align(Alignment.Center), strokeWidth = 2.dp)
        }
        Text(
            "$n",
            Modifier.align(Alignment.BottomStart).padding(4.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = 7.dp, vertical = 1.dp),
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
        )
        IconButton(onClick = onRemove, modifier = Modifier.align(Alignment.TopEnd).size(30.dp)) {
            Icon(Icons.Outlined.Close, s.remove, tint = Color.White, modifier = Modifier.background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(2.dp))
        }
    }
}

@Composable
private fun ResultCard(r: ToolResult, nav: NavHostController) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.CheckCircle, null, tint = Color(0xFF4ADE80))
            HGap(8)
            Text(r.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        r.note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (r is ToolResult.Pdf && r.files.isNotEmpty()) {
            r.files.forEach { f ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DocThumb(f, Modifier.size(36.dp, 48.dp))
                    HGap(10)
                    Column(Modifier.weight(1f)) {
                        Text(stripPdf(f.name), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                        Text(formatSize(f.length()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { ctx.shareFiles(listOf(f)) }) { Icon(Icons.Outlined.Share, s.share) }
                    TextButton(onClick = {
                        if (r.files.size == 1) nav.openResult(f) else nav.navigate(Routes.viewer(f))
                    }) { Text(s.open) }
                }
            }
            if (r.files.size > 1) {
                OutlinedButton(onClick = { ctx.shareFiles(r.files) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Share, null); HGap(6); Text(s.shareAll)
                }
            }
        }
    }
}
