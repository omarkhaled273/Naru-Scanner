package com.naru.scanner.ui.text

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.ocr.Ocr
import com.naru.scanner.ocr.OcrLang
import com.naru.scanner.pdf.PasswordRequired
import com.naru.scanner.pdf.TextPage
import com.naru.scanner.ui.common.ChoiceChips
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

fun Context.copyText(text: String) {
    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("text", text))
}

/** استخراج النص: من طبقة النص لو موجودة، أو بالقراءة من الصورة (عربي وإنجليزي على الموبايل). */
@Composable
fun TextScreen(nav: NavHostController, file: File) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    val pages = remember { mutableStateListOf<TextPage>() }
    var force by remember { mutableStateOf(false) }
    var lang by remember { mutableStateOf(OcrLang.BOTH) }
    var total by remember { mutableStateOf(0) }
    var running by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(force, lang) {
        pages.clear()
        running = true
        error = null
        try {
            Ocr.readFile(ctx, file, lang, force) { _, n, p -> withContext(Dispatchers.Main) { total = n; pages.add(p) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: PasswordRequired) {
            error = s.cantOpenLocked
        } catch (e: Throwable) {
            error = s.problemWith(e.message ?: "")
        }
        running = false
    }

    val anyOcr = pages.any { it.ocr }
    val all = { pages.filter { it.text.isNotBlank() }.joinToString("\n\n") { it.text } }
    val hasText = pages.any { it.text.isNotBlank() }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch(Dispatchers.Main) {
            val t = all()
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri, "w")!!.use { it.write(t.toByteArray()) } }.isSuccess }
            ctx.toast(if (ok) s.savedToDevice else s.cantSave)
        }
    }

    Scaffold(
        topBar = { NaruTopBar(title = s.tText, subtitle = stripPdf(file.name), onBack = { nav.popBackStack() }) },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Act(s.copyAll, Icons.Outlined.ContentCopy, hasText, Modifier.weight(1f)) { ctx.copyText(all()); ctx.toast(s.textCopied) }
                    Act(s.shareText, Icons.Outlined.Share, hasText, Modifier.weight(1f)) {
                        val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, all().take(200_000))
                        runCatching { ctx.startActivity(Intent.createChooser(i, s.share)) }
                    }
                    Act(s.saveTxt, Icons.Outlined.SaveAlt, hasText, Modifier.weight(1f)) { saver.launch(stripPdf(file.name) + ".txt") }
                    if (!force) Act(s.readFromImage, Icons.Outlined.DocumentScanner, !running, Modifier.weight(1f)) { force = true }
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (anyOcr || force) Box(Modifier.padding(horizontal = 16.dp)) {
                ChoiceChips(listOf(OcrLang.BOTH to s.langBoth, OcrLang.AR to s.langAr, OcrLang.EN to "English"), lang) { if (!running) lang = it }
            }
            if (running) Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (total > 0) s.vReading((pages.size + 1).coerceAtMost(total), total) else s.working, style = MaterialTheme.typography.labelLarge)
                if (total > 0) LinearProgressIndicator(progress = { pages.size.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (hasText) Text(
                if (anyOcr) s.textFromOcr else s.textFromLayer, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
            )
            val e = error
            when {
                e != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EmptyState(s.cantOpen, e) }
                !running && !hasText -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EmptyState(s.noTextFound, if (force) "" else s.textFromLayer) }
                else -> LazyColumn(
                    Modifier.fillMaxSize().testTag("textPages"),
                    contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(pages) { i, p ->
                        if (p.text.isBlank()) return@itemsIndexed
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (total > 1) Text(s.pageLabel + " ${i + 1}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            SelectionContainer {
                                Text(p.text, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content), modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Act(label: String, icon: ImageVector, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp).alpha(if (enabled) 1f else 0.4f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}
