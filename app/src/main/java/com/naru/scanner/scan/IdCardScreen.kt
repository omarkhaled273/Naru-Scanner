package com.naru.scanner.scan

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddAPhoto
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.naru.scanner.i18n.LocalStr
import com.naru.scanner.pdf.IdKind
import com.naru.scanner.pdf.MM
import com.naru.scanner.pdf.PdfTools
import com.naru.scanner.settings.ScanFilter
import com.naru.scanner.ui.Routes
import com.naru.scanner.ui.common.ChoiceChips
import com.naru.scanner.ui.common.NaruTopBar
import com.naru.scanner.ui.common.ProgressDialog
import com.naru.scanner.ui.common.TextInputDialog
import com.naru.scanner.util.MediaSaver
import com.naru.scanner.util.prettyStamp
import com.naru.scanner.util.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** البطاقة على ورقة A4: الوش والضهر بمقاسهم الحقيقي، مع قص ولف وتبديل. */
@Composable
fun IdCardScreen(nav: NavHostController) {
    val ctx = LocalContext.current
    val s = LocalStr.current
    val scope = rememberCoroutineScope()
    val pages = ScanSession.pages
    val kind = ScanSession.idKind ?: IdKind.CARD
    var sel by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf<Float?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf(false) }

    LaunchedEffect(pages.size) { if (pages.isEmpty() && !finished) nav.popBackStack() }
    val base = if (kind == IdKind.PASSPORT) s.idPassportKind else s.idCardKind
    val name = ScanSession.docName.ifBlank { base + " " + prettyStamp() }
    val current = pages.getOrNull(sel.coerceIn(0, (pages.size - 1).coerceAtLeast(0)))

    fun save(image: Boolean) {
        saving = 0f
        scope.launch(Dispatchers.Main) {
            val r = runCatching {
                if (image) { ScanSession.saveIdImage(ctx, name) { saving = it }; null } else ScanSession.saveIdPdf(ctx, name) { saving = it }
            }
            saving = null
            r.onSuccess { f ->
                finished = true
                if (f == null) {
                    ctx.toast(s.savedIn(MediaSaver.displayPath(name)))
                    nav.popBackStack(Routes.HOME, inclusive = false)
                } else nav.navigate(Routes.viewer(f)) { popUpTo(Routes.HOME) }
                ScanSession.clear(ctx)
            }.onFailure { ctx.toast(s.problemWith(it.message ?: "")) }
        }
    }

    BackHandler { nav.popBackStack() }

    Scaffold(
        topBar = {
            NaruTopBar(title = name, subtitle = s.idSheetSub, onBack = { nav.popBackStack() }, onTitleClick = { renaming = true }) {
                Button(
                    onClick = { save(false) }, enabled = pages.isNotEmpty() && saving == null,
                    contentPadding = PaddingValues(horizontal = 14.dp), modifier = Modifier.padding(end = 8.dp),
                ) {
                    Icon(Icons.Outlined.PictureAsPdf, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(s.savePdf, fontWeight = FontWeight.Bold)
                }
            }
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
                Column(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(top = 10.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.size, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 10.dp))
                        ChoiceChips(listOf(1f to s.idRealSize, (if (kind == IdKind.CARD) 1.5f else 1.4f) to s.idBigger), ScanSession.idScale) { ScanSession.idScale = it }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(ScanFilter.ORIGINAL, ScanFilter.ENHANCED, ScanFilter.GRAY, ScanFilter.BW).forEach { f ->
                            val on = current?.filter == f
                            Text(
                                f.label(s), style = MaterialTheme.typography.labelLarge,
                                color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.clip(RoundedCornerShape(50))
                                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .clickable { pages.forEach { it.filter = f } }.padding(horizontal = 16.dp, vertical = 9.dp),
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Act(s.crop, Icons.Outlined.Crop) { current?.let { nav.navigate("crop/${it.id}") } }
                        Act(s.rotate, Icons.Outlined.RotateRight) { current?.let { it.rotation = (it.rotation + 90) % 360; it.version++ } }
                        Act(s.retake, Icons.Outlined.Replay) { current?.let { ScanSession.retakeId = it.id; nav.popBackStack() } }
                        if (kind.faces > 1) Act(s.idSwap, Icons.Outlined.SwapVert) { if (pages.size == 2) { pages.add(pages.removeAt(0)); sel = 1 - sel.coerceIn(0, 1) } }
                        Act(s.saveImages, Icons.Outlined.Collections) { save(true) }
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest).padding(18.dp), contentAlignment = Alignment.Center) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                BoxWithConstraints(
                    Modifier.aspectRatio(595.28f / 841.89f).shadow(8.dp, RoundedCornerShape(4.dp)).background(Color.White).testTag("idSheet"),
                ) {
                    val k = maxWidth.value / 595.28f
                    val faces = pages.toList()
                    val previews = faces.map { p ->
                        val b by produceState<Bitmap?>(null, p.key()) { value = ScanSession.preview(ctx, p, 1100) }
                        b
                    }
                    val missing = kind.faces - faces.size
                    val land = faces.mapIndexed { i, _ -> previews[i]?.let { it.width >= it.height } ?: true } + List(missing.coerceAtLeast(0)) { true }
                    PdfTools.cardSlots(kind, ScanSession.idScale, land).forEachIndexed { i, r ->
                        val shape = RoundedCornerShape((kind.radiusMm * MM * ScanSession.idScale * k).dp)
                        val m = Modifier.offset((r[0] * k).dp, (r[1] * k).dp).size((r[2] * k).dp, (r[3] * k).dp)
                        if (i < faces.size) {
                            Box(
                                m.clip(shape).background(Color(0xFFF1F1F1))
                                    .border(if (i == sel && faces.size > 1) 2.5.dp else 0.5.dp, if (i == sel && faces.size > 1) MaterialTheme.colorScheme.primary else Color(0xFFCCCCCC), shape)
                                    .clickable { sel = i }.testTag("idFace$i"),
                                contentAlignment = Alignment.Center,
                            ) {
                                val b = previews[i]
                                if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.High)
                                else CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                            }
                        } else {
                            Column(
                                m.clip(shape).background(Color(0xFFF6F6F6)).border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f), shape)
                                    .clickable { ScanSession.retakeId = null; nav.popBackStack() },
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(Icons.Outlined.AddAPhoto, null, tint = MaterialTheme.colorScheme.primary)
                                Text(s.idAddBack, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
    }

    saving?.let { ProgressDialog(s.processing, it, "${(it * 100).toInt()}%") }
    if (renaming) TextInputDialog(
        title = s.fileName, initial = name, label = s.fileName,
        onConfirm = { v -> renaming = false; if (v.isNotBlank()) ScanSession.docName = v.trim() },
        onDismiss = { renaming = false },
    )
}

@Composable
private fun Act(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 6.dp).width(64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null)
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, textAlign = TextAlign.Center)
    }
}
