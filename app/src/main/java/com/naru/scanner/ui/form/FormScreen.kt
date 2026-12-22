package com.naru.scanner.ui.form

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.data.Library
import com.naru.scanner.data.PublicFolder
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.pdf.FieldKind
import com.naru.scanner.pdf.FormField
import com.naru.scanner.pdf.FormInfo
import com.naru.scanner.pdf.PdfForms
import com.naru.scanner.pdf.PdfSession
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.common.ChoiceChips
import com.naru.scanner.ui.common.ConfirmDialog
import com.naru.scanner.ui.common.EmptyState
import com.naru.scanner.ui.common.LabeledRow
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.ui.openResult
import com.naru.scanner.util.stripPdf
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** ملء نموذج PDF: كل خانة بصورة من مكانها على الصفحة + مكان الإجابة. */
@Composable
fun FormScreen(nav: NavHostController, file: File) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    val info by produceState<Result<FormInfo>?>(null, file.absolutePath) {
        value = withContext(Dispatchers.IO) { runCatching { PdfForms.read(file) } }
    }
    val session by produceState<PdfSession?>(null, file.absolutePath) { value = runCatching { PdfSession.open(file) }.getOrNull() }
    DisposableEffect(session) { val x = session; onDispose { x?.close() } }
    val values = remember { mutableStateMapOf<String, String>() }
    var saving by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }

    fun back() { if (values.isNotEmpty()) leaving = true else nav.popBackStack() }
    BackHandler { back() }

    fun save() {
        if (values.isEmpty()) { ctx.toast(s.formNothing); return }
        saving = true
        val v = values.toMap()
        scope.launch(Dispatchers.Main) {
            val out = Library.newFile(ctx, stripPdf(file.name) + " - " + s.sufFilled)
            val r = withContext(Dispatchers.IO) { runCatching { PdfForms.fill(file, null, out, v) } }
            saving = false
            r.onSuccess { PublicFolder.syncAsync(ctx); nav.openResult(out) }.onFailure { ctx.toast(s.problemWith(it.message ?: "")) }
        }
    }

    val fields = info?.getOrNull()?.fields.orEmpty()
    Scaffold(
        topBar = { NaruTopBar(title = s.tForm, subtitle = stripPdf(file.name), onBack = { back() }) },
        bottomBar = {
            if (fields.isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(s.formHint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { save() }, enabled = !saving, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text(s.formSave, fontWeight = FontWeight.Bold) }
                }
            }
        },
    ) { pad ->
        val i = info
        when {
            i == null -> Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            i.isFailure -> Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { EmptyState(s.cantOpen, s.cantOpenLocked) }
            fields.isEmpty() -> Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(s.formNone, if (i.getOrNull()?.dynamicXfa == true) s.formXfa else s.formNoneBody) {
                    Button(onClick = {
                        nav.popBackStack()
                        nav.navigate(Routes.edit(file, "text"))
                    }) { Text(s.formWrite) }
                }
            }
            else -> LazyColumn(
                Modifier.padding(pad).fillMaxSize().imePadding().testTag("formFields"),
                contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(fields, key = { n, f -> "$n:" + f.name }) { n, f ->
                    if (n == 0 || fields[n - 1].page != f.page) Text(
                        s.pageLabel + " ${f.page + 1}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 8.dp),
                    )
                    FieldCard(f, session, values[f.name] ?: f.value) { values[f.name] = it }
                }
            }
        }
    }
    if (saving) ProgressDialog(s.saving, null)
    if (leaving) ConfirmDialog(
        title = s.discardTitle, text = s.discardBody, confirm = s.leave, destructive = true,
        onConfirm = { leaving = false; nav.popBackStack() }, onDismiss = { leaving = false },
    )
}

@Composable
private fun FieldCard(f: FormField, session: PdfSession?, value: String, onChange: (String) -> Unit) {
    val s = LocalStr.current
    val crop by produceState<Bitmap?>(null, session, f.name) { this.value = session?.let { cropOf(it, f) } }
    // أسماء زي Text1 مالهاش معنى للمستخدم: الصورة اللي فوق بتوضّح المكان
    val label = f.label.takeIf { l -> l.isNotBlank() && !Regex("(?i)(text|check ?box|field|untitled|undefined|group|radio|button)?[ _.\\-]*\\d*(\\[\\d+])?").matches(l) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        crop?.let { b ->
            Image(
                b.asImageBitmap(), null, contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth().aspectRatio(b.width.toFloat() / b.height).clip(RoundedCornerShape(12.dp)).background(Color.White)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
            )
        }
        when (f.kind) {
            FieldKind.TEXT, FieldKind.MULTILINE -> OutlinedTextField(
                value = value, onValueChange = onChange, singleLine = f.kind == FieldKind.TEXT, minLines = if (f.kind == FieldKind.MULTILINE) 3 else 1,
                label = label?.let { { Text(it, maxLines = 1) } }, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("field:" + f.name),
            )
            FieldKind.CHECK -> LabeledRow(label ?: s.formYes) {
                Checkbox(checked = value == PdfForms.YES, onCheckedChange = { onChange(if (it) PdfForms.YES else "") }, modifier = Modifier.testTag("field:" + f.name))
            }
            FieldKind.RADIO, FieldKind.CHOICE -> {
                Row { Text(label ?: s.formChoose, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                ChoiceChips(f.options, value) { onChange(it) }
            }
        }
    }
}

/** جزء الصفحة حوالين الخانة (الخانة نفسها متعلّمة بلون خفيف). */
private suspend fun cropOf(session: PdfSession, f: FormField): Bitmap? {
    val sz = session.allSizes().getOrNull(f.page) ?: return null
    val pw = sz[0].toFloat()
    val ph = sz[1].toFloat()
    val full = session.render(f.page, 1100) ?: return null
    return withContext(Dispatchers.Default) {
        val k = full.width / pw
        // عرض الصفحة كله: اسم الخانة ممكن يكون على يمينها أو شمالها
        val w = pw
        val h = min(ph, max(f.rect[3] + 34f, 62f))
        val x = (f.rect[0] + f.rect[2] / 2 - w / 2).coerceIn(0f, pw - w)
        val y = (f.rect[1] + f.rect[3] / 2 - h / 2).coerceIn(0f, ph - h)
        val out = Bitmap.createBitmap((w * k).roundToInt().coerceAtLeast(1), (h * k).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(out)
        c.drawColor(android.graphics.Color.WHITE)
        c.drawBitmap(full, -x * k, -y * k, null)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FF7A1A }
        val r = android.graphics.RectF((f.rect[0] - x) * k, (f.rect[1] - y) * k, (f.rect[0] + f.rect[2] - x) * k, (f.rect[1] + f.rect[3] - y) * k)
        c.drawRoundRect(r, 6f, 6f, p)
        p.style = android.graphics.Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = 0xFFFF7A1A.toInt()
        c.drawRoundRect(r, 6f, 6f, p)
        full.recycle()
        out
    }
}
