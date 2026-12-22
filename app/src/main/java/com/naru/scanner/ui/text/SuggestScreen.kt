package com.naru.scanner.ui.text

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.data.FileMeta
import com.naru.scanner.data.Library
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.ocr.Ocr
import com.naru.scanner.ocr.OcrLang
import com.naru.scanner.pdf.NameSuggest
import com.naru.scanner.pdf.Suggestion
import com.naru.scanner.pdf.TextPage
import com.naru.scanner.pdf.Thumbs
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.common.DocThumb
import com.naru.scanner.ui.common.HGap
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.common.SectionCard
import com.naru.scanner.ui.files.FolderDialog
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** اقتراح اسم وفولدر من كلام أول صفحة. المستخدم بيراجع ويوافق. */
@Composable
fun SuggestScreen(nav: NavHostController, file: File) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    var found by remember { mutableStateOf<Suggestion?>(null) }
    var name by remember { mutableStateOf(stripPdf(file.name)) }
    var folder by remember { mutableStateOf(FileMeta.folder(file.name)) }
    var picking by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(file.absolutePath) {
        var page = TextPage(emptyList())
        try {
            Ocr.readFile(ctx, file, OcrLang.BOTH, forceOcr = false, maxPages = 1) { _, _, p -> page = p }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // ملف محمي أو بايظ: مفيش اقتراح
        }
        val r = NameSuggest.suggest(page, s.ar)
        found = r
        r.names.firstOrNull()?.let { name = it }
        if (folder == null) folder = r.folder?.let { FileMeta.canonical(it) }
    }

    fun save() {
        saving = true
        scope.launch(Dispatchers.Main) {
            val out = withContext(Dispatchers.IO) {
                runCatching {
                    val base = if (Library.isInLibrary(ctx, file)) file else Library.keep(ctx, file)
                    Library.rename(ctx, base, name) ?: base
                }.getOrNull()
            }
            saving = false
            if (out == null) { ctx.toast(s.cantRename); return@launch }
            FileMeta.setFolder(listOf(out.name), folder)
            Thumbs.invalidate()
            PublicFolder.syncAsync(ctx)
            ctx.toast(s.saved)
            // الشاشات القديمة كانت ماسكة الاسم القديم: بنرجع للرئيسية ونفتح الملف بالاسم الجديد
            nav.navigate(Routes.viewer(out)) { popUpTo(Routes.HOME) }
        }
    }

    Scaffold(topBar = { NaruTopBar(title = s.tSuggest, subtitle = stripPdf(file.name), onBack = { nav.popBackStack() }) }) { pad ->
        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DocThumb(file, Modifier.size(84.dp, 110.dp))
                HGap(14)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val f = found
                    Text(
                        when { f == null -> s.suggestReading; f.names.isEmpty() -> s.suggestNone; else -> s.suggestions },
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    )
                    if (f == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            found?.names?.forEachIndexed { i, n ->
                val on = n == name
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                        .clickable { name = n }.testTag("suggest$i").padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                    HGap(10)
                    Text(n, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            SectionCard(s.docName) {
                OutlinedTextField(value = name, onValueChange = { name = it }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            }
            SectionCard(s.folder) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Folder, null, tint = MaterialTheme.colorScheme.primary)
                    Text(folder?.let { FileMeta.label(it) } ?: s.noFolder, Modifier.weight(1f).padding(horizontal = 10.dp), fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { picking = true }) { Text(s.change) }
                }
            }
            Button(onClick = { save() }, enabled = name.isNotBlank() && !saving && found != null, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(s.save, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.height(20.dp))
        }
    }
    if (picking) FolderDialog(folder, onPick = { folder = it; picking = false }, onDismiss = { picking = false })
}
